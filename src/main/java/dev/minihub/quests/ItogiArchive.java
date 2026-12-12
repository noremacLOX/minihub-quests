package dev.minihub.quests;

import dev.minihub.questwire.ItogiData;
import dev.minihub.questwire.ItogiData.Stat;
import dev.minihub.questwire.ItogiWire;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Pattern;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/**
 * Archive of finished matches in config/minihub-quests/itogi/&lt;id&gt;.json.gz, history index, all-time profiles and
 * the network answers for the results screen. File work runs on one background thread; replies go back through
 * the server thread.
 */
final class ItogiArchive {
    static final String OVERWORLD = "minecraft:overworld";
    private static final String SUFFIX = ".json.gz";
    private static final Pattern SAFE_ID = Pattern.compile("[0-9A-Za-z-]{1,64}");
    /** Token bucket per player: up to BURST requests at once, refilled at one per second. */
    private static final int BURST = 3;
    private static final long REFILL_MS = 1000;
    /** Archive files above this are trimmed (tracks downsampled, terrain reduced) before they are kept. */
    static final long MAX_ARCHIVE_BYTES = 1_500_000L;
    /** A player with more than this still queued for sending gets "wait" instead of a new answer. */
    private static final long MAX_QUEUED_BYTES = 4L * 1024 * 1024;
    private static final int MAX_CACHED_PROFILES = 256;
    private static final String RECORDING_FILE = "recording.txt";
    private static final String BROKEN_DIR = "broken";
    /** Open "nominations" is sent at most this long after the match finished, once per match id. */
    private static final long OPEN_WINDOW_MS = 60_000L;
    private static final java.util.Set<String> announced = ConcurrentHashMap.newKeySet();

    private record PlayerSum(UUID id, String name, int place, int cells, Map<String, Long> stats, Map<String, Integer> items) {}

    /** cells: null for matches archived before the cell list existed. */
    private record Summary(ItogiData.Header header, List<PlayerSum> players, List<ItogiData.Cell> cells, Map<UUID, String> teamOf) {
        boolean has(UUID player) { return players.stream().anyMatch(entry -> entry.id().equals(player)); }
    }

    private record Bucket(double tokens, long at) {}

    private static ExecutorService IO = newExecutor();
    /** Parts waiting to be sent, one per player per tick so a big answer never floods the connection. */
    private static final Map<UUID, java.util.ArrayDeque<ItogiWire.Part>> outgoing = new ConcurrentHashMap<>();
    /** Game id that was being recorded when the server stopped last time ("" = none). */
    private static volatile String recordingBeforeStart = "";

    private static ExecutorService newExecutor() {
        return Executors.newSingleThreadExecutor(runnable -> {
            var thread = new Thread(runnable, "MiniHub Quests itogi");
            thread.setDaemon(true);
            return thread;
        });
    }
    /** Newest first. Only touched on the IO thread. */
    private static final List<Summary> summaries = new ArrayList<>();
    private static final Map<UUID, ItogiData.Profile> profiles = new HashMap<>();
    /** All-time cell statistics, computed on the first CELLS request. Only touched on the IO thread. */
    private static ItogiData.CellStats cellStats;
    /** Per-player cell statistics, cleared together with {@link #cellStats}. Only touched on the IO thread. */
    private static final Map<UUID, ItogiData.CellStats> playerCellStats = new HashMap<>();
    private static final Map<UUID, Bucket> buckets = new ConcurrentHashMap<>();
    private static volatile ItogiData.Match last;
    private static volatile List<String> lastNames = List.of();

    private ItogiArchive() {}

    static Path directory() {
        return FabricLoader.getInstance().getConfigDir().resolve("minihub-quests").resolve("itogi");
    }

    private static Path file(String id) {
        return directory().resolve(id + SUFFIX);
    }

    // ---- lifecycle ----

    static void register() {
        ItogiWire.register();
        ServerPlayNetworking.registerGlobalReceiver(ItogiWire.Request.TYPE, (payload, context) ->
            request(context.player(), payload));
    }

    /** Reads the stored archive in the background and seeds the all-time title board. Called when the server starts. */
    static void load(MinecraftServer server) {
        buckets.clear();
        outgoing.clear();
        if (IO.isShutdown()) IO = newExecutor();
        try {
            var marker = directory().resolve(RECORDING_FILE);
            recordingBeforeStart = Files.exists(marker) ? Files.readString(marker).trim() : "";
        } catch (IOException | RuntimeException failure) {
            recordingBeforeStart = "";
        }
        IO.execute(() -> {
            summaries.clear();
            profiles.clear();
            cellStats = null;
            playerCellStats.clear();
            last = null;
            lastNames = List.of();
            var dir = directory();
            if (!Files.isDirectory(dir)) {
                seedTitles(server);
                return;
            }
            var matches = new ArrayList<ItogiData.Match>();
            try (var files = Files.list(dir)) {
                for (Path path : files.filter(path -> path.getFileName().toString().endsWith(SUFFIX)).toList()) {
                    try {
                        var match = ItogiWire.read(path, ItogiData.Match.class);
                        if (match != null && match.id() != null) {
                            summaries.add(summarize(match));
                            if (last == null || match.startedAt() > last.startedAt()) last = match;
                        }
                    } catch (IOException | RuntimeException failure) {
                        // Kept, not deleted (player data is never deleted), but moved out of the way so it does not count.
                        QuestsMod.LOG.warn("Unreadable match archive {} moved to {}/", path, BROKEN_DIR, failure);
                        try {
                            Files.createDirectories(dir.resolve(BROKEN_DIR));
                            Files.move(path, dir.resolve(BROKEN_DIR).resolve(path.getFileName()), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                        } catch (IOException | RuntimeException moveFailure) {
                            QuestsMod.LOG.warn("Could not move the unreadable archive {}", path, moveFailure);
                        }
                    }
                }
            } catch (IOException failure) {
                QuestsMod.LOG.error("Could not list the match archive {}", dir, failure);
            }
            summaries.sort(Comparator.comparingLong((Summary entry) -> entry.header().startedAt()).reversed());
            if (last != null) lastNames = names(last);
            QuestsMod.LOG.info("Loaded {} archived Bingo matches", summaries.size());
            seedTitles(server);
        });
    }

    /** IO thread: counts every archived match not counted yet, oldest first, then publishes the board. */
    private static void seedTitles(MinecraftServer server) {
        try {
            TitleBoard.load();
            for (int i = summaries.size() - 1; i >= 0; i--) countTitles(summaries.get(i));
            Titles.publish(server, TitleBoard.snapshot(), true);
        } catch (RuntimeException failure) {
            QuestsMod.LOG.error("Could not build the titles board", failure);
        }
    }

    private static boolean countTitles(Summary summary) {
        return TitleBoard.count(summary.header().id(), summary.players().stream().map(player -> new TitleBoard.Played(
            player.id(), player.name(), player.place() == 1, player.cells(), player.stats())).toList());
    }

    /** Waits up to 10 s for queued archive writes. Called when the server stops. */
    static void shutdown() {
        IO.shutdown();
        try {
            if (!IO.awaitTermination(10, java.util.concurrent.TimeUnit.SECONDS)) {
                QuestsMod.LOG.warn("Match archive writes did not finish within 10 s");
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
        outgoing.clear();
    }

    /** Game id that was being recorded when the server stopped last time, "" if none. */
    static String recordingBeforeStart() {
        return recordingBeforeStart;
    }

    /** Remembers the game being recorded ("" clears it), so a restart in the middle of it is recognised. */
    static void markRecording(String id) {
        if (id.isEmpty()) recordingBeforeStart = "";
        if (IO.isShutdown()) return;
        IO.execute(() -> {
            try {
                var marker = directory().resolve(RECORDING_FILE);
                if (id.isEmpty()) {
                    Files.deleteIfExists(marker);
                } else {
                    Files.createDirectories(marker.getParent());
                    Files.writeString(marker, id);
                }
            } catch (IOException failure) {
                QuestsMod.LOG.warn("Could not update the match recording marker", failure);
            }
        });
    }

    // ---- storing ----

    /** Archives a finished match and opens the nominations tab for participants with the HUD. */
    static void store(MinecraftServer server, ItogiData.Match original) {
        if (original.id() == null || !SAFE_ID.matcher(original.id()).matches()) {
            QuestsMod.LOG.error("Not archiving Bingo match with an unsafe id {}", original.id());
            return;
        }
        int keep = QuestAdmin.itogiKeep();
        long finishedAt = System.currentTimeMillis();
        IO.execute(() -> {
            ItogiData.Match match = original;
            try {
                long started = System.nanoTime();
                ItogiWire.write(file(match.id()), match);
                long bytes = Files.size(file(match.id()));
                for (int level = 1; bytes > MAX_ARCHIVE_BYTES && level <= 6; level++) {
                    match = trim(match, level);
                    ItogiWire.write(file(match.id()), match);
                    QuestsMod.LOG.warn("Bingo match {} was {} KB, trimmed (step {}) to {} KB", match.id(), bytes / 1024, level,
                        Files.size(file(match.id())) / 1024);
                    bytes = Files.size(file(match.id()));
                }
                QuestsMod.LOG.info("Archived Bingo match {}: {} KB in {} ms ({} tracks, {} chunks, {} events, {} terrain chunks)",
                    match.id(), bytes / 1024, (System.nanoTime() - started) / 1_000_000, match.tracks().size(),
                    match.chunks().size(), match.events().size(), match.terrain().size());
                summaries.removeIf(entry -> entry.header().id().equals(original.id()));
                summaries.addFirst(summarize(match));
                last = match;
                lastNames = names(match);
                profiles.clear();
                cellStats = null;
            playerCellStats.clear();
                prune(keep);
            } catch (IOException | RuntimeException failure) {
                QuestsMod.LOG.error("Could not archive Bingo match {}", match.id(), failure);
                return;
            }
            try {
                if (countTitles(summaries.getFirst())) Titles.publish(server, TitleBoard.snapshot(), false);
            } catch (RuntimeException failure) {
                QuestsMod.LOG.error("Could not update the titles board with match {}", original.id(), failure);
            }
            server.execute(() -> {
                // The only automatic Open: once per match, right after its file was written, to participants online now.
                if (System.currentTimeMillis() - finishedAt > OPEN_WINDOW_MS || !announced.add(original.id())) return;
                for (var player : original.players()) {
                    var online = server.getPlayerList().getPlayer(player.id());
                    if (online != null && ServerPlayNetworking.canSend(online, ItogiWire.Open.TYPE)) {
                        ServerPlayNetworking.send(online, new ItogiWire.Open(original.id(), "nominations"));
                    }
                }
            });
        });
    }

    /**
     * Makes an oversized match smaller, harder at each level: 1 tracks every 2nd point, 2 terrain of visited chunks
     * only (no ring), 3 half the terrain, 4 tracks every 4th point, 5 no terrain, 6 no chunk visits.
     */
    private static ItogiData.Match trim(ItogiData.Match match, int level) {
        var tracks = match.tracks();
        var terrain = match.terrain();
        var chunks = match.chunks();
        if (level == 1 || level == 4) tracks = tracks.stream().map(track -> every(track, 2)).toList();
        if (level == 2) {
            var visited = new java.util.HashSet<String>();
            for (var chunk : chunks) visited.add(chunk.dimension() + ":" + chunk.cx() + ":" + chunk.cz());
            terrain = terrain.stream().filter(chunk -> visited.contains(chunk.dimension() + ":" + chunk.cx() + ":" + chunk.cz())).toList();
        }
        if (level == 3) terrain = terrain.subList(0, terrain.size() / 2);
        if (level == 5) terrain = List.of();
        if (level == 6) chunks = List.of();
        return new ItogiData.Match(match.id(), match.startedAt(), match.durationSec(), match.goal(), match.mode(), match.completed(),
            match.spawnX(), match.spawnZ(), match.teams(), match.players(), List.copyOf(tracks), List.copyOf(chunks), match.events(),
            match.race(), List.copyOf(terrain), match.cells(), match.coinLog());
    }

    /** Keeps every n-th point of a track plus its last point. */
    private static ItogiData.Track every(ItogiData.Track track, int n) {
        int size = track.t().length;
        var keep = new it.unimi.dsi.fastutil.ints.IntArrayList();
        for (int i = 0; i < size; i += n) keep.add(i);
        if (size > 0 && keep.getInt(keep.size() - 1) != size - 1) keep.add(size - 1);
        int[] t = new int[keep.size()], x = new int[keep.size()], y = new int[keep.size()], z = new int[keep.size()];
        for (int i = 0; i < keep.size(); i++) {
            int at = keep.getInt(i);
            t[i] = track.t()[at];
            x[i] = track.x()[at];
            y[i] = track.y()[at];
            z[i] = track.z()[at];
        }
        return new ItogiData.Track(track.player(), track.dimension(), t, x, y, z);
    }

    /** Applies a new keep limit right away. */
    static void keepChanged() {
        int keep = QuestAdmin.itogiKeep();
        IO.execute(() -> prune(keep));
    }

    private static void prune(int keep) {
        while (summaries.size() > keep) {
            var removed = summaries.removeLast();
            try {
                Files.deleteIfExists(file(removed.header().id()));
            } catch (IOException failure) {
                QuestsMod.LOG.warn("Could not remove old match archive {}", removed.header().id(), failure);
            }
            profiles.clear();
            cellStats = null;
            playerCellStats.clear();
        }
    }

    private static Summary summarize(ItogiData.Match match) {
        var items = new HashMap<UUID, Map<String, Integer>>();
        for (var event : match.events()) {
            if ("CELL".equals(event.kind()) && event.actor() != null && event.item() != null && !event.item().isEmpty()) {
                items.computeIfAbsent(event.actor(), id -> new HashMap<>()).merge(event.item(), 1, Integer::sum);
            }
        }
        var players = match.players().stream().map(player -> new PlayerSum(player.id(), player.name(), player.place(),
            player.cells(), player.stats() == null ? Map.of() : Map.copyOf(player.stats()),
            Map.copyOf(items.getOrDefault(player.id(), Map.of())))).toList();
        var winner = match.teams().stream().filter(team -> team.place() == 1).findFirst().orElse(null);
        String winnerName = "";
        int winnerColor = 0xAAAAAA;
        if (winner != null) {
            winnerColor = winner.color();
            winnerName = winner.name();
            if (winner.members().size() == 1) {
                winnerName = match.players().stream().filter(player -> player.id().equals(winner.members().getFirst()))
                    .map(ItogiData.Player::name).findFirst().orElse(winnerName);
            }
        }
        var header = new ItogiData.Header(match.id(), match.startedAt(), match.durationSec(), match.goal() == null ? "" : match.goal(),
            winnerName, winnerColor, match.players().size(), false);
        var teamOf = new HashMap<UUID, String>();
        for (var team : match.teams()) if (team.members() != null) for (var member : team.members()) teamOf.put(member, team.id());
        return new Summary(header, players, match.cells() == null ? null : List.copyOf(match.cells()), Map.copyOf(teamOf));
    }

    private static List<String> names(ItogiData.Match match) {
        return match.players().stream().map(ItogiData.Player::name).filter(name -> name != null && !name.isBlank()).sorted().toList();
    }

    // ---- requests ----

    private static boolean allow(UUID player) {
        long now = System.currentTimeMillis();
        var bucket = buckets.getOrDefault(player, new Bucket(BURST, now));
        double tokens = Math.min(BURST, bucket.tokens() + (now - bucket.at()) / (double) REFILL_MS);
        if (tokens < 1) {
            buckets.put(player, new Bucket(tokens, now));
            return false;
        }
        buckets.put(player, new Bucket(tokens - 1, now));
        return true;
    }

    static void disconnect(ServerPlayer player) {
        buckets.remove(player.getUUID());
        outgoing.remove(player.getUUID());
    }

    /** Sends at most one queued part per player each server tick. */
    static void tick(MinecraftServer server) {
        if (outgoing.isEmpty()) return;
        try {
            sendQueued(server);
        } catch (RuntimeException failure) {
            outgoing.clear();
            QuestsMod.LOG.error("Could not send queued results parts", failure);
        }
    }

    private static void sendQueued(MinecraftServer server) {
        for (var iterator = outgoing.entrySet().iterator(); iterator.hasNext(); ) {
            var entry = iterator.next();
            var queue = entry.getValue();
            var online = server.getPlayerList().getPlayer(entry.getKey());
            if (online == null || !ServerPlayNetworking.canSend(online, ItogiWire.Part.TYPE)) {
                iterator.remove();
                continue;
            }
            ItogiWire.Part part;
            synchronized (queue) {
                part = queue.poll();
                if (queue.isEmpty()) iterator.remove();
            }
            if (part != null) ServerPlayNetworking.send(online, part);
        }
    }

    private static long queuedBytes(UUID player) {
        var queue = outgoing.get(player);
        if (queue == null) return 0;
        synchronized (queue) {
            return queue.stream().mapToLong(part -> part.data().length).sum();
        }
    }

    private static void request(ServerPlayer player, ItogiWire.Request request) {
        var kind = request.kind();
        String arg = request.arg() == null ? "" : request.arg();
        var server = player.level().getServer();
        UUID requester = player.getUUID();
        if (!allow(requester)) {
            ServerPlayNetworking.send(player, ItogiWire.error(kind, arg, "Слишком часто. Подожди секунду."));
            return;
        }
        if (queuedBytes(requester) > MAX_QUEUED_BYTES) {
            ServerPlayNetworking.send(player, ItogiWire.error(kind, arg, "Предыдущие итоги ещё загружаются. Подожди."));
            return;
        }
        IO.execute(() -> {
            List<ItogiWire.Part> parts;
            try {
                parts = switch (kind) {
                    case INDEX -> ItogiWire.encode(kind, "", index(requester));
                    case MATCH -> match(arg);
                    case PROFILE -> profile(arg);
                    case CELLS -> cellsReply(arg);
                };
            } catch (RuntimeException failure) {
                QuestsMod.LOG.error("Could not answer the results request {} {}", kind, arg, failure);
                parts = List.of(ItogiWire.error(kind, arg, "Не удалось прочитать итоги"));
            }
            var reply = parts;
            server.execute(() -> {
                if (server.getPlayerList().getPlayer(requester) == null) return;
                var queue = outgoing.computeIfAbsent(requester, id -> new java.util.ArrayDeque<>());
                synchronized (queue) {
                    queue.addAll(reply);
                }
            });
        });
    }

    private static ItogiData.Index index(UUID requester) {
        var headers = summaries.stream().map(entry -> {
            var header = entry.header();
            return new ItogiData.Header(header.id(), header.startedAt(), header.durationSec(), header.goal(), header.winnerName(),
                header.winnerColor(), header.players(), entry.has(requester));
        }).toList();
        return new ItogiData.Index(headers, QuestAdmin.itogiKeep());
    }

    private static List<ItogiWire.Part> match(String arg) {
        String id = arg;
        if (id.isEmpty()) {
            if (summaries.isEmpty()) return List.of(ItogiWire.error(ItogiWire.Kind.MATCH, arg, "Сохранённых матчей пока нет"));
            id = summaries.getFirst().header().id();
        }
        String wanted = id;
        if (!SAFE_ID.matcher(wanted).matches() || summaries.stream().noneMatch(entry -> entry.header().id().equals(wanted))) {
            return List.of(ItogiWire.error(ItogiWire.Kind.MATCH, arg, "Матч не найден в архиве"));
        }
        try {
            // The archive file already holds gzip JSON in the wire format: send its bytes as they are.
            return parts(ItogiWire.Kind.MATCH, wanted, Files.readAllBytes(file(wanted)));
        } catch (IOException failure) {
            QuestsMod.LOG.warn("Could not read archived match {}", wanted, failure);
            return List.of(ItogiWire.error(ItogiWire.Kind.MATCH, arg, "Файл матча повреждён"));
        }
    }

    private static List<ItogiWire.Part> parts(ItogiWire.Kind kind, String key, byte[] all) {
        int total = Math.max(1, (all.length + ItogiWire.PART_BYTES - 1) / ItogiWire.PART_BYTES);
        if (total > ItogiWire.MAX_PARTS) return List.of(ItogiWire.error(kind, key, "Данные матча слишком большие"));
        var parts = new ArrayList<ItogiWire.Part>(total);
        for (int i = 0; i < total; i++) {
            parts.add(new ItogiWire.Part(kind, key, i, total, "", java.util.Arrays.copyOfRange(all,
                i * ItogiWire.PART_BYTES, Math.min(all.length, (i + 1) * ItogiWire.PART_BYTES))));
        }
        return parts;
    }

    private static List<ItogiWire.Part> profile(String arg) {
        UUID id;
        try {
            id = UUID.fromString(arg);
        } catch (IllegalArgumentException invalid) {
            return List.of(ItogiWire.error(ItogiWire.Kind.PROFILE, arg, "Неизвестный игрок"));
        }
        var profile = profiles.get(id);
        if (profile == null) {
            profile = computeProfile(id);
            if (profile.matches() > 0) {
                if (profiles.size() >= MAX_CACHED_PROFILES) profiles.clear();
                profiles.put(id, profile);
            }
        }
        if (profile.matches() == 0) return List.of(ItogiWire.error(ItogiWire.Kind.PROFILE, arg, "Игрок ещё не играл в сохранённых матчах"));
        return ItogiWire.encode(ItogiWire.Kind.PROFILE, arg, profile);
    }

    private static ItogiData.Profile computeProfile(UUID id) {
        var chronological = new ArrayList<>(summaries);
        java.util.Collections.reverse(chronological);
        String name = "";
        int matches = 0, wins = 0, streak = 0, bestStreak = 0;
        var totals = new TreeMap<String, Long>();
        var records = new TreeMap<String, Long>();
        var items = new HashMap<String, Integer>();
        var lastCells = new ArrayList<Integer>();
        for (var summary : chronological) {
            var player = summary.players().stream().filter(entry -> entry.id().equals(id)).findFirst().orElse(null);
            if (player == null) continue;
            matches++;
            if (player.name() != null && !player.name().isBlank()) name = player.name();
            if (player.place() == 1) {
                wins++;
                streak++;
                bestStreak = Math.max(bestStreak, streak);
            } else {
                streak = 0;
            }
            player.stats().forEach((key, value) -> {
                totals.merge(key, value, Long::sum);
                records.merge(key, value, Math::max);
            });
            player.items().forEach((item, count) -> items.merge(item, count, Integer::sum));
            lastCells.add(player.cells());
        }
        String favorite = items.entrySet().stream().max(Map.Entry.<String, Integer>comparingByValue()
            .thenComparing(Map.Entry.comparingByKey(Comparator.reverseOrder()))).map(Map.Entry::getKey).orElse("");
        var recent = lastCells.subList(Math.max(0, lastCells.size() - 10), lastCells.size());
        var ranks = new TreeMap<String, Integer>();
        if (matches > 0) {
            ranks.put("wins", rank(id, entry -> entry.place() == 1 ? 1L : 0L));
            ranks.put("distance", rank(id, entry -> entry.stats().getOrDefault(Stat.DISTANCE, 0L)));
            ranks.put(Stat.CELLS, rank(id, entry -> (long) entry.cells()));
        }
        return new ItogiData.Profile(id, name, matches, wins, bestStreak, totals, records, favorite,
            favorite.isEmpty() ? 0 : items.get(favorite), List.copyOf(recent), ranks);
    }

    /** Place of a player among everyone in the archive by the all-time total of a value (1 = best). */
    private static int rank(UUID id, java.util.function.ToLongFunction<PlayerSum> value) {
        var sums = new HashMap<UUID, Long>();
        for (var summary : summaries) {
            for (var player : summary.players()) sums.merge(player.id(), value.applyAsLong(player), Long::sum);
        }
        long mine = sums.getOrDefault(id, 0L);
        return 1 + (int) sums.values().stream().filter(other -> other > mine).count();
    }

    private static List<ItogiWire.Part> cellsReply(String arg) {
        if (arg.isEmpty()) return ItogiWire.encode(ItogiWire.Kind.CELLS, "", cellStats());
        UUID id;
        try { id = UUID.fromString(arg); } catch (IllegalArgumentException bad) {
            return List.of(ItogiWire.error(ItogiWire.Kind.CELLS, arg, "Неверный игрок"));
        }
        return ItogiWire.encode(ItogiWire.Kind.CELLS, arg, playerCellStats.computeIfAbsent(id, ItogiArchive::computeCellStats));
    }

    /** Cell statistics of one player over the matches he played (see {@link ItogiData.CellStat}). */
    private static ItogiData.CellStats computeCellStats(UUID me) {
        record Acc(int[] counts, long[] timeSum, ItogiData.Label[] label) {}
        var items = new TreeMap<String, Acc>();
        int matches = 0;
        for (var summary : summaries) {
            if (summary.cells() == null || !summary.has(me)) continue;
            matches++;
            String myTeam = summary.teamOf() == null ? null : summary.teamOf().get(me);
            var once = new java.util.HashSet<String>();
            for (var cell : summary.cells()) {
                if (cell == null || cell.item() == null || cell.item().isEmpty() || !once.add(cell.item())) continue;
                var acc = items.computeIfAbsent(cell.item(), item -> new Acc(new int[4], new long[1], new ItogiData.Label[1]));
                if (cell.label() != null) acc.label()[0] = cell.label();
                acc.counts()[0]++; // appeared
                if (me.equals(cell.firstPlayer())) {
                    acc.counts()[1]++; // closedSelf
                    acc.timeSum()[0] += Math.max(0, cell.t());
                } else if (myTeam != null && cell.capturedBy() != null && cell.capturedBy().contains(myTeam)) {
                    acc.counts()[2]++; // closedTeam
                }
            }
        }
        var cells = new ArrayList<ItogiData.CellStat>();
        items.forEach((item, acc) -> {
            int appeared = acc.counts()[0], self = acc.counts()[1], team = acc.counts()[2];
            cells.add(new ItogiData.CellStat(item, appeared, self + team, appeared - self - team,
                self == 0 ? -1 : (int) (acc.timeSum()[0] / self), "", 0, acc.label()[0], self, team));
        });
        cells.sort(Comparator.comparingInt(ItogiData.CellStat::appeared).reversed().thenComparing(ItogiData.CellStat::item));
        return new ItogiData.CellStats(matches, List.copyOf(cells));
    }

    private static ItogiData.CellStats cellStats() {
        if (cellStats == null) cellStats = computeCellStats();
        return cellStats;
    }

    /** All-time Bingo cell statistics (idea 18). Matches without a cell list (older archives) are skipped. */
    private static ItogiData.CellStats computeCellStats() {
        record Acc(int[] counts, long[] timeSum, Map<UUID, Integer> firsts, ItogiData.Label[] label) {}
        var items = new TreeMap<String, Acc>();
        var names = new HashMap<UUID, String>();
        int matches = 0;
        // Oldest first, so the newest name of a player wins.
        var chronological = new ArrayList<>(summaries);
        java.util.Collections.reverse(chronological);
        for (var summary : chronological) {
            for (var player : summary.players()) if (player.name() != null && !player.name().isBlank()) names.put(player.id(), player.name());
            if (summary.cells() == null) continue;
            matches++;
            var once = new java.util.HashSet<String>();
            for (var cell : summary.cells()) {
                if (cell == null || cell.item() == null || cell.item().isEmpty() || !once.add(cell.item())) continue;
                var acc = items.computeIfAbsent(cell.item(), item -> new Acc(new int[2], new long[1], new HashMap<>(), new ItogiData.Label[1]));
                if (cell.label() != null) acc.label()[0] = cell.label();
                acc.counts()[0]++;
                boolean done = cell.capturedBy() != null && !cell.capturedBy().isEmpty() || cell.firstPlayer() != null;
                if (!done) continue;
                acc.counts()[1]++;
                acc.timeSum()[0] += Math.max(0, cell.t());
                if (cell.firstPlayer() != null) acc.firsts().merge(cell.firstPlayer(), 1, Integer::sum);
            }
        }
        var cells = new ArrayList<ItogiData.CellStat>();
        items.forEach((item, acc) -> {
            int appeared = acc.counts()[0], completed = acc.counts()[1];
            var top = acc.firsts().entrySet().stream().max(Map.Entry.<UUID, Integer>comparingByValue()
                .thenComparing(entry -> names.getOrDefault(entry.getKey(), ""), Comparator.reverseOrder())).orElse(null);
            cells.add(new ItogiData.CellStat(item, appeared, completed, appeared - completed,
                completed == 0 ? -1 : (int) (acc.timeSum()[0] / completed),
                top == null ? "" : names.getOrDefault(top.getKey(), top.getKey().toString().substring(0, 8)),
                top == null ? 0 : top.getValue(), acc.label()[0]));
        });
        cells.sort(Comparator.comparingInt(ItogiData.CellStat::appeared).reversed().thenComparing(ItogiData.CellStat::item));
        return new ItogiData.CellStats(matches, List.copyOf(cells));
    }

    // ---- commands ----

    static List<String> lastNames() {
        return lastNames;
    }

    /** Chat lines of /bingo stats from the newest archived match, or null when there is none. */
    static List<Component> statsLines(String name) {
        var match = last;
        if (match == null) return null;
        var player = match.players().stream().filter(entry -> entry.name().equalsIgnoreCase(name)).findFirst().orElse(null);
        if (player == null) return List.of();
        var lines = new ArrayList<Component>();
        var team = match.teams().stream().filter(entry -> entry.id().equals(player.teamId())).findFirst().orElse(null);
        var displayName = Component.literal(player.name());
        if (team != null) displayName.withStyle(style -> style.withColor(team.color()));
        lines.add(Component.empty().append(Component.literal("Бинго • Последний матч").withStyle(ChatFormatting.AQUA))
            .append(" • ").append(displayName));
        var stats = player.stats();
        line(lines, "Смерти", Long.toString(stats.getOrDefault(Stat.DEATHS, 0L)));
        line(lines, "Убито мобов", Long.toString(stats.getOrDefault(Stat.MOB_KILLS, 0L)));
        line(lines, "Получено урона", String.format(java.util.Locale.ROOT, "%d HP", stats.getOrDefault(Stat.DAMAGE_TAKEN, 0L)));
        line(lines, "Добыто блоков", Long.toString(stats.getOrDefault(Stat.BLOCKS_MINED, 0L)));
        line(lines, "Пройдено", String.format(java.util.Locale.ROOT, "%d бл.", stats.getOrDefault(Stat.DISTANCE, 0L)));
        line(lines, "Прыжки", Long.toString(stats.getOrDefault(Stat.JUMPS, 0L)));
        line(lines, "Клеток", Integer.toString(player.cells()));
        line(lines, "Чанков открыто", Long.toString(stats.getOrDefault(Stat.CHUNKS, 0L)));
        return lines;
    }

    private static void line(List<Component> lines, String title, String value) {
        lines.add(Component.empty().append(Component.literal(title).withStyle(ChatFormatting.AQUA)).append(": ")
            .append(Component.literal(value).withStyle(ChatFormatting.YELLOW)));
    }

    /** /bingo map and history: opens the HUD screen or explains how to get it. */
    static int open(ServerPlayer player, boolean history) {
        var match = last;
        if (!history && match == null) {
            player.sendSystemMessage(Component.literal("Итоги завершённого матча Бинго пока недоступны."));
            return 0;
        }
        if (!ServerPlayNetworking.canSend(player, ItogiWire.Open.TYPE)) {
            player.sendSystemMessage(Component.literal("Карта и история матчей открываются в клиентском моде MiniHub Quests HUD. "
                + "Без него итоги приходят в чат, статистика игрока: " + BingoCommands.root() + " stats <ник>").withStyle(ChatFormatting.GRAY));
            return 0;
        }
        ServerPlayNetworking.send(player, history ? new ItogiWire.Open("", "history") : new ItogiWire.Open(match.id(), "map"));
        return 1;
    }
}
