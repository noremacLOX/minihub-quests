package dev.minihub.quests;

import dev.minihub.questwire.ItogiData;
import dev.minihub.questwire.ItogiData.Stat;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.TextColor;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

/**
 * Records one Bingo match for the post-match screens: positions every 40 ticks, first chunk visitors,
 * extended stats, events, card cells and the team race. Everything lives on the server thread.
 * Units in the finished match: distances in blocks, damage_taken in HP (1 heart = 2 HP), farthest in blocks from
 * the overworld spawn (overworld positions only).
 */
final class MatchRecorder {
    static final int SAMPLE_TICKS = 40;
    static final int CELL_POLL_TICKS = 20;
    /** Jump between two 2 s samples that splits a track even without a teleport hook (elytra can do ~70). */
    static final int TELEPORT_BREAK = 160;
    static final int MAX_EVENTS = 4000;
    /** Slots at the end of the event list kept for FINISH, CELL and LEAD. */
    static final int RESERVED_EVENTS = 500;
    private static final Set<String> ESSENTIAL = Set.of("FINISH", "CELL", "LEAD");
    /** JOIN + LEAVE events per player per match; later reconnects still flip the state but are not logged. */
    static final int MAX_PRESENCE_EVENTS = 20;
    /** Radius (blocks) searched for portal blocks at the entry or exit of a dimension change. */
    static final int PORTAL_RADIUS = 2;
    /** A participant this close (blocks, horizontal) to a structure's bounding box gets the STRUCTURE event. */
    static final int STRUCTURE_RANGE = 48;
    /** Ticks after a shop/event teleport during which a dimension change is not counted as a portal. */
    static final int NAMED_TELEPORT_TICKS = 5;
    /** Entries kept per Player.detail map (the most frequent ones). */
    static final int DETAIL_TOP = 30;
    static final String DETAIL_BLOCKS = "blocks_mined", DETAIL_KILLS = "mob_kills", DETAIL_DEATHS = "deaths";

    /** Vanilla stats counted in centimetres; converted to blocks when the match is built. */
    private static final Set<String> CENTIMETRES = Set.of(Stat.WALK, Stat.SPRINT, Stat.CROUCH, Stat.SWIM, Stat.UNDERWATER,
        Stat.ON_WATER, Stat.BOAT, Stat.HORSE, Stat.PIG, Stat.MINECART, Stat.ELYTRA, Stat.CLIMB, Stat.FALL, Stat.FLY, Stat.DISTANCE,
        Stat.RIDING);
    /** Keys every player (and so every team) always has, 0 when nothing happened. */
    private static final List<String> ALWAYS = List.of(Stat.DISTANCE, Stat.CHUNKS, Stat.DEATHS, Stat.MOB_KILLS, Stat.QUESTS,
        Stat.COINS, Stat.CELLS);

    private static final class Segment {
        final String dimension;
        final IntArrayList t = new IntArrayList(), x = new IntArrayList(), y = new IntArrayList(), z = new IntArrayList();
        Segment(String dimension) { this.dimension = dimension; }
        void add(int time, int px, int py, int pz) { t.add(time); x.add(px); y.add(py); z.add(pz); }
        int lastX() { return x.getInt(x.size() - 1); }
        int lastZ() { return z.getInt(z.size() - 1); }

        /** Path length in blocks along the samples. */
        double length() {
            double sum = 0;
            for (int i = 1; i < t.size(); i++) {
                double dx = x.getInt(i) - x.getInt(i - 1), dy = y.getInt(i) - y.getInt(i - 1), dz = z.getInt(i) - z.getInt(i - 1);
                sum += Math.sqrt(dx * dx + dy * dy + dz * dz);
            }
            return sum;
        }
    }

    private static final class Rec {
        final UUID id;
        final int order;
        String name;
        final List<Segment> segments = new ArrayList<>();
        Segment current;
        boolean breakNext;
        long lastChunk = Long.MIN_VALUE;
        String lastChunkDimension = "";
        long farthestSq = -1;
        int farX, farZ;
        final Map<String, Long> stats = new LinkedHashMap<>();
        int coins, quests, chunks;
        /** Last observed position, used as the portal entry point. */
        int lastX, lastY, lastZ;
        String lastDimension;
        ServerLevel lastLevel;
        boolean respawn, away;
        int presenceEvents;
        /** Far in the past; Long.MIN_VALUE would overflow in nowTick - namedTeleportTick. */
        long namedTeleportTick = -1_000_000L;
        Rec(UUID id, int order, String name) { this.id = id; this.order = order; this.name = name; }
        /** Player.detail: "blocks_mined" / "mob_kills" / "deaths" -> registry id -> count. */
        final Map<String, Map<String, Long>> detail = new HashMap<>();
        void add(String key, long amount) { stats.merge(key, amount, Long::sum); }
        void detail(String map, String id, long amount) {
            detail.computeIfAbsent(map, key -> new HashMap<>()).merge(id, amount, Long::sum);
        }

        /** Top {@link #DETAIL_TOP} per map, most frequent first (ties by id); empty maps are left out. */
        Map<String, Map<String, Long>> topDetail() {
            var result = new TreeMap<String, Map<String, Long>>();
            detail.forEach((map, counts) -> {
                var top = new LinkedHashMap<String, Long>();
                counts.entrySet().stream()
                    .sorted(Map.Entry.<String, Long>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey()))
                    .limit(DETAIL_TOP).forEach(entry -> top.put(entry.getKey(), entry.getValue()));
                if (!top.isEmpty()) result.put(map, top);
            });
            return result;
        }
    }

    private static final class CellRec {
        final String item;
        final String objective;
        final Set<String> teams = new LinkedHashSet<>();
        UUID first;
        int t = -1;
        CellRec(String objective, String item) { this.objective = objective; this.item = item; }
    }

    private static String game = "";
    private static long startedAt;
    private static long startTick;
    private static long nowTick;
    private static int spawnX, spawnZ;
    private static MinecraftServer server;
    private static final Map<UUID, Rec> players = new LinkedHashMap<>();
    private static final Set<UUID> atStart = new HashSet<>();
    private static final Map<String, ItogiData.ChunkVisit> chunks = new LinkedHashMap<>();
    private static final List<ItogiData.Event> events = new ArrayList<>();
    private static final List<ItogiData.TeamPoint> race = new ArrayList<>();
    private static final Map<String, Integer> teamCells = new HashMap<>();
    private static final Set<String> captures = new HashSet<>();
    private static final Map<String, CellRec> cells = new LinkedHashMap<>();
    private static final Set<String> dimensionFirsts = new HashSet<>();
    private static final Set<String> structuresSeen = new HashSet<>();
    private static final Map<String, BoundingBox> structureBoxes = new HashMap<>();
    private static final ItogiTerrain terrain = new ItogiTerrain();
    private static String leader = "";
    /** The match was already running before this server start: recorded data is incomplete, not archived. */
    private static boolean partial;
    private static final Map<String, Long> failureLogged = new HashMap<>();

    private MatchRecorder() {}

    static boolean recording() {
        return !game.isEmpty();
    }

    static String game() {
        return game;
    }

    private static final List<ItogiData.CoinGain> coinLog = new ArrayList<>();

    private static void reset() {
        game = "";
        coinLog.clear();
        players.clear();
        atStart.clear();
        chunks.clear();
        events.clear();
        race.clear();
        teamCells.clear();
        captures.clear();
        cells.clear();
        dimensionFirsts.clear();
        structuresSeen.clear();
        structureBoxes.clear();
        terrain.clear();
        leader = "";
        partial = false;
    }

    /** Logs a recorder failure at most once a minute per hook; the recorder must never break the server. */
    private static void failed(String where, RuntimeException failure) {
        long now = System.currentTimeMillis();
        Long last = failureLogged.get(where);
        if (last != null && now - last < 60_000) return;
        failureLogged.put(where, now);
        QuestsMod.LOG.error("Match recorder failed in {} (further errors here are muted for a minute)", where, failure);
    }

    /** Called every server tick after QuestRounds.sync. */
    static void tick(MinecraftServer current) {
        try {
            tick0(current);
        } catch (RuntimeException failure) {
            failed("tick", failure);
        }
    }

    private static void tick0(MinecraftServer current) {
        server = current;
        nowTick = Integer.toUnsignedLong(current.getTickCount());
        var rounds = QuestsMod.ROUNDS;
        String played = rounds.current().playedGame();
        if (rounds.playing() && !played.isEmpty() && !played.equals(game) && !played.equals(rounds.current().podiumGame())) {
            start(current, played);
        }
        if (!recording()) return;
        if (rounds.playing() && played.equals(game)) {
            for (ServerPlayer player : current.getPlayerList().getPlayers()) {
                if (!participant(player)) continue;
                observe(player);
            }
            if ((nowTick - startTick) % CELL_POLL_TICKS == 0) {
                pollBingo();
                // The disconnect event does not reach every connection (carpet bots): also notice missing players here.
                for (var rec : players.values()) if (!rec.away && current.getPlayerList().getPlayer(rec.id) == null) leave(rec);
            }
        }
        terrain.tick(current, ItogiTerrain.BUDGET_NANOS);
    }

    private static void start(MinecraftServer current, String id) {
        reset();
        game = id;
        startedAt = System.currentTimeMillis();
        startTick = nowTick;
        var rounds = QuestsMod.ROUNDS.source();
        var spawn = rounds == null ? current.overworld().getRespawnData().pos() : rounds.spawn(current);
        spawnX = spawn.getX();
        spawnZ = spawn.getZ();
        for (ServerPlayer player : current.getPlayerList().getPlayers()) {
            if (participant(player)) atStart.add(player.getUUID());
        }
        var source = QuestsMod.ROUNDS.source();
        if (source != null) {
            for (var cell : source.cardCells()) cell(cell.objective(), cell.item());
            for (var capture : source.captures()) {
                captures.add(capture.objective() + "/" + capture.player());
                captured(cell(capture.objective(), capture.item()), capture.player());
            }
            teamCells.putAll(source.teamCells());
        }
        teamCells.forEach((team, count) -> racePoint(team, 0, count, true));
        if (id.equals(ItogiArchive.recordingBeforeStart())) {
            partial = true;
            QuestsMod.LOG.warn("Bingo match {} was already running before this server start: its results are incomplete and will not be archived", id);
        } else {
            ItogiArchive.markRecording(id);
            QuestsMod.LOG.info("Recording Bingo match {} for the results screen", id);
        }
    }

    /** Drops the recording of a match that ended without a result (forfeit, cancel). */
    static void abort(String finishedGame) {
        if (!finishedGame.equals(game)) return;
        QuestsMod.LOG.info("Bingo match {} ended without a result: recording dropped", finishedGame);
        reset();
        ItogiArchive.markRecording("");
    }

    static boolean participant(ServerPlayer player) {
        return QuestsMod.canProgress(player) && QuestsMod.ROUNDS.team(player.getUUID()) != null;
    }

    private static int time() {
        return (int) Math.max(0, (nowTick - startTick) / 20);
    }

    private static Rec rec(ServerPlayer player) {
        UUID id = player.getUUID();
        var rec = players.get(id);
        if (rec == null) {
            rec = new Rec(id, players.size(), player.getGameProfile().name());
            players.put(id, rec);
            if (time() > 0 && !atStart.contains(id)) join(player, rec, false);
        } else if (rec.away) {
            rec.away = false;
            join(player, rec, true);
        }
        rec.name = player.getGameProfile().name();
        return rec;
    }

    private static void join(ServerPlayer player, Rec rec, boolean again) {
        if (++rec.presenceEvents > MAX_PRESENCE_EVENTS) return;
        var team = QuestsMod.ROUNDS.team(player.getUUID());
        int t = time();
        String clock = String.format(java.util.Locale.ROOT, "%d:%02d", t / 60, t % 60);
        event(player, "JOIN", null, team == null ? "" : team.id(), 0,
            rec.name + (again ? " вернулся на " : " присоединился на ") + clock);
    }

    private static String dimension(Level level) {
        return level.dimension().identifier().toString();
    }

    private static void observe(ServerPlayer player) {
        if (player.isDeadOrDying()) return;
        var rec = rec(player);
        ServerLevel level = (ServerLevel) player.level();
        String dimension = dimension(level);
        int bx = player.getBlockX(), by = player.getBlockY(), bz = player.getBlockZ();
        if (rec.lastDimension != null && !dimension.equals(rec.lastDimension)) {
            // Respawning after death and shop/event teleports are not portals.
            // Only real portal use counts: a portal block at the entry or the exit. Respawns, /tp and shop or event
            // teleports change the dimension without one.
            boolean viaPortal = !rec.respawn && nowTick - rec.namedTeleportTick > NAMED_TELEPORT_TICKS
                && (nearPortal(level, bx, by, bz) || rec.lastLevel != null && nearPortal(rec.lastLevel, rec.lastX, rec.lastY, rec.lastZ));
            if (viaPortal) portal(player, rec, rec.lastDimension, dimension);
            rec.namedTeleportTick = -1_000_000L;
            rec.breakNext = true;
        }
        rec.respawn = false;
        // Chunk visits and the farthest point are cheap, check them every tick so fast players skip nothing.
        int cx = bx >> 4, cz = bz >> 4;
        long chunk = ChunkPos.pack(cx, cz);
        if (chunk != rec.lastChunk || !dimension.equals(rec.lastChunkDimension)) {
            rec.lastChunk = chunk;
            rec.lastChunkDimension = dimension;
            String key = dimension + ":" + cx + ":" + cz;
            if (!chunks.containsKey(key)) {
                chunks.put(key, new ItogiData.ChunkVisit(dimension, cx, cz, player.getUUID(), time()));
                rec.chunks++;
                terrain.enqueueVisited(level.dimension(), cx, cz);
            }
            structures(player, rec, level, cx, cz);
        }
        if (level.dimension().equals(Level.OVERWORLD)) {
            long dx = bx - spawnX, dz = bz - spawnZ, distance = dx * dx + dz * dz;
            if (distance > rec.farthestSq) {
                rec.farthestSq = distance;
                rec.farX = bx;
                rec.farZ = bz;
            }
        }
        rec.lastX = bx;
        rec.lastY = by;
        rec.lastZ = bz;
        rec.lastDimension = dimension;
        rec.lastLevel = level;
        if ((nowTick - startTick) % SAMPLE_TICKS != 0 && rec.current != null && !rec.breakNext
                && rec.current.dimension.equals(dimension)) return;
        if (rec.current == null || rec.breakNext || !rec.current.dimension.equals(dimension)
                || Math.abs(rec.current.lastX() - bx) > TELEPORT_BREAK || Math.abs(rec.current.lastZ() - bz) > TELEPORT_BREAK) {
            rec.current = new Segment(dimension);
            rec.segments.add(rec.current);
            rec.breakNext = false;
        } else if (!rec.current.t.isEmpty() && rec.current.t.getInt(rec.current.t.size() - 1) == time()) {
            return;
        }
        rec.current.add(time(), bx, by, bz);
    }

    /**
     * Portal use: two DIMENSION events with the same t, item = target dimension id. The first is the entry point
     * (dimension = where the player came from), the second the exit point (dimension = target).
     */
    private static void portal(ServerPlayer player, Rec rec, String from, String to) {
        boolean first = !to.equals(ItogiArchive.OVERWORLD) && dimensionFirsts.add(to);
        add(new ItogiData.Event(time(), "DIMENSION", rec.id, null, from, rec.lastX, rec.lastY, rec.lastZ, to, 0,
            rec.name + " вошёл в портал"));
        event(player, "DIMENSION", null, to, 0, rec.name + (first ? " первый " : " ") + ItogiText.inDimension(to));
    }

    private static boolean nearPortal(ServerLevel level, int x, int y, int z) {
        var pos = new net.minecraft.core.BlockPos.MutableBlockPos();
        for (int dx = -PORTAL_RADIUS; dx <= PORTAL_RADIUS; dx++) {
            for (int dy = -PORTAL_RADIUS; dy <= PORTAL_RADIUS + 1; dy++) {
                for (int dz = -PORTAL_RADIUS; dz <= PORTAL_RADIUS; dz++) {
                    pos.set(x + dx, y + dy, z + dz);
                    if (!level.isLoaded(pos)) continue;
                    var block = level.getBlockState(pos).getBlock();
                    if (block == net.minecraft.world.level.block.Blocks.NETHER_PORTAL || block == net.minecraft.world.level.block.Blocks.END_PORTAL
                        || block == net.minecraft.world.level.block.Blocks.END_GATEWAY) return true;
                }
            }
        }
        return false;
    }

    /** STRUCTURE events for structures referenced by the chunks around the player, once per structure per match. */
    private static void structures(ServerPlayer player, Rec rec, ServerLevel level, int cx, int cz) {
        try {
            var registry = level.registryAccess().lookupOrThrow(Registries.STRUCTURE);
            String dimension = dimension(level);
            int px = player.getBlockX(), pz = player.getBlockZ();
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    var chunk = level.getChunkSource().getChunkNow(cx + dx, cz + dz);
                    if (chunk == null) continue;
                    for (var entry : chunk.getAllReferences().entrySet()) {
                        if (entry.getValue().isEmpty()) continue;
                        var id = registry.getKey(entry.getKey());
                        if (id == null) continue;
                        String name = ItogiText.structure(id.getPath());
                        if (name == null) continue;
                        for (long start : entry.getValue()) {
                            String key = dimension + "|" + id + "|" + start;
                            if (structuresSeen.contains(key)) continue;
                            var box = structureBoxes.get(key);
                            if (box == null) {
                                // Never load chunks here: skip until the start chunk is loaded anyway.
                                var startChunk = level.getChunkSource().getChunkNow(ChunkPos.getX(start), ChunkPos.getZ(start));
                                if (startChunk == null) continue;
                                var structureStart = startChunk.getStartForStructure(entry.getKey());
                                if (structureStart == null || !structureStart.isValid()) {
                                    structuresSeen.add(key);
                                    continue;
                                }
                                box = structureStart.getBoundingBox();
                                structureBoxes.put(key, box);
                            }
                            int ox = Math.max(0, Math.max(box.minX() - px, px - box.maxX()));
                            int oz = Math.max(0, Math.max(box.minZ() - pz, pz - box.maxZ()));
                            if ((long) ox * ox + (long) oz * oz > (long) STRUCTURE_RANGE * STRUCTURE_RANGE) continue;
                            structuresSeen.add(key);
                            var center = box.getCenter();
                            add(new ItogiData.Event(time(), "STRUCTURE", rec.id, null, dimension, center.getX(), center.getY(),
                                center.getZ(), id.toString(), 0, name));
                        }
                    }
                }
            }
        } catch (RuntimeException failure) {
            QuestsMod.LOG.debug("Could not check structures near {}", player.getGameProfile().name(), failure);
        }
    }

    private static CellRec cell(String objective, String item) {
        return cells.computeIfAbsent(objective, key -> new CellRec(objective, item == null || item.isEmpty() ? objective : item));
    }

    private static void captured(CellRec cell, UUID player) {
        var team = QuestsMod.ROUNDS.team(player);
        if (team != null) cell.teams.add(team.id());
        if (cell.first == null) {
            cell.first = player;
            cell.t = time();
        }
    }

    private static void pollBingo() {
        var source = QuestsMod.ROUNDS.source();
        if (source == null) return;
        for (var cell : source.cardCells()) cell(cell.objective(), cell.item());
        for (var capture : source.captures()) {
            if (!captures.add(capture.objective() + "/" + capture.player())) continue;
            captured(cell(capture.objective(), capture.item()), capture.player());
            var player = server.getPlayerList().getPlayer(capture.player());
            var rec = players.get(capture.player());
            String name = rec != null ? rec.name : player != null ? player.getGameProfile().name() : "Игрок";
            String item = capture.item().isEmpty() ? capture.objective() : capture.item();
            if (player != null) event(player, "CELL", null, item, 0, name + " взял клетку");
            else add(new ItogiData.Event(time(), "CELL", capture.player(), null, "", 0, 0, 0, item, 0, name + " взял клетку"));
        }
        var current = source.teamCells();
        boolean changed = false;
        for (var entry : current.entrySet()) {
            Integer before = teamCells.put(entry.getKey(), entry.getValue());
            if (before == null || before.intValue() != entry.getValue()) {
                racePoint(entry.getKey(), time(), entry.getValue(), false);
                changed = true;
            }
        }
        if (changed) updateLeader(source);
    }

    /** One race point per team and second; a repeat of the same count is dropped unless it is the start or the end. */
    private static void racePoint(String team, int t, int count, boolean always) {
        for (int i = race.size() - 1; i >= 0; i--) {
            var point = race.get(i);
            if (!point.teamId().equals(team)) continue;
            if (point.t() == t) {
                race.set(i, new ItogiData.TeamPoint(team, t, count));
                return;
            }
            if (point.cells() == count && !always) return;
            break;
        }
        race.add(new ItogiData.TeamPoint(team, t, count));
    }

    private static void updateLeader(RoundSource source) {
        int best = teamCells.values().stream().mapToInt(Integer::intValue).max().orElse(0);
        if (best <= 0) return;
        var top = teamCells.entrySet().stream().filter(entry -> entry.getValue() == best).map(Map.Entry::getKey).toList();
        if (top.size() != 1 || top.getFirst().equals(leader)) return;
        boolean first = leader.isEmpty();
        leader = top.getFirst();
        var team = source.allTeams().stream().filter(entry -> entry.id().equals(leader)).findFirst().orElse(null);
        String name = teamName(leader, team == null ? null : team.color());
        UUID actor = team == null || team.members().isEmpty() ? null : team.members().getFirst();
        add(new ItogiData.Event(time(), "LEAD", actor, null, "", 0, 0, 0, leader, 0,
            name + (first ? " вышла вперёд" : " снова 1-я")));
    }

    private static void event(ServerPlayer actor, String kind, UUID target, String item, int coins, String text) {
        add(new ItogiData.Event(time(), kind, actor.getUUID(), target, dimension(actor.level()),
            actor.getBlockX(), actor.getBlockY(), actor.getBlockZ(), item, coins, text));
    }

    private static void add(ItogiData.Event event) {
        if (events.size() >= MAX_EVENTS) return;
        if (events.size() >= MAX_EVENTS - RESERVED_EVENTS && !ESSENTIAL.contains(event.kind())) return;
        events.add(event);
    }

    // ---- hooks from the rest of the mod ----

    static void stat(ServerPlayer player, net.minecraft.stats.Stat<?> stat, int amount) {
        try {
            stat0(player, stat, amount);
        } catch (RuntimeException failure) {
            failed("stat", failure);
        }
    }

    private static void stat0(ServerPlayer player, net.minecraft.stats.Stat<?> stat, int amount) {
        if (!recording() || amount <= 0 || !participant(player)) return;
        var rec = rec(player);
        if (stat.getType() == Stats.BLOCK_MINED) {
            rec.add(Stat.BLOCKS_MINED, amount);
            if (stat.getValue() instanceof net.minecraft.world.level.block.Block block) {
                rec.detail(DETAIL_BLOCKS, BuiltInRegistries.BLOCK.getKey(block).toString(), amount);
            }
            return;
        }
        if (stat.getType() == Stats.ENTITY_KILLED) {
            if (stat.getValue() instanceof net.minecraft.world.entity.EntityType<?> type) {
                rec.detail(DETAIL_KILLS, BuiltInRegistries.ENTITY_TYPE.getKey(type).toString(), amount);
            }
            return;
        }
        if (stat.getType() != Stats.CUSTOM) return;
        var id = stat.getValue();
        String key = null;
        boolean movement = true;
        if (Stats.WALK_ONE_CM.equals(id)) key = Stat.WALK;
        else if (Stats.SPRINT_ONE_CM.equals(id)) key = Stat.SPRINT;
        else if (Stats.CROUCH_ONE_CM.equals(id)) key = Stat.CROUCH;
        else if (Stats.SWIM_ONE_CM.equals(id)) key = Stat.SWIM;
        else if (Stats.WALK_UNDER_WATER_ONE_CM.equals(id)) key = Stat.UNDERWATER;
        else if (Stats.WALK_ON_WATER_ONE_CM.equals(id)) key = Stat.ON_WATER;
        else if (Stats.BOAT_ONE_CM.equals(id)) key = Stat.BOAT;
        else if (Stats.HORSE_ONE_CM.equals(id)) key = Stat.HORSE;
        else if (Stats.PIG_ONE_CM.equals(id)) key = Stat.PIG;
        else if (Stats.STRIDER_ONE_CM.equals(id) || Stats.HAPPY_GHAST_ONE_CM.equals(id) || Stats.NAUTILUS_ONE_CM.equals(id)) key = Stat.RIDING;
        else if (Stats.MINECART_ONE_CM.equals(id)) key = Stat.MINECART;
        else if (Stats.AVIATE_ONE_CM.equals(id)) key = Stat.ELYTRA;
        else if (Stats.CLIMB_ONE_CM.equals(id)) key = Stat.CLIMB;
        else if (Stats.FLY_ONE_CM.equals(id)) key = Stat.FLY;
        else {
            movement = false;
            if (Stats.FALL_ONE_CM.equals(id)) key = Stat.FALL;
            else if (Stats.DEATHS.equals(id)) key = Stat.DEATHS;
            else if (Stats.MOB_KILLS.equals(id)) key = Stat.MOB_KILLS;
            else if (Stats.DAMAGE_TAKEN.equals(id)) key = Stat.DAMAGE_TAKEN;
            else if (Stats.JUMP.equals(id)) key = Stat.JUMPS;
        }
        if (key == null) return;
        rec.add(key, amount);
        if (key.equals(Stat.HORSE) || key.equals(Stat.PIG)) rec.add(Stat.RIDING, amount);
        if (movement) rec.add(Stat.DISTANCE, amount);
    }

    /** DEATH event: item = damage type id ("minecraft:fall"), text = ready Russian line. */
    static void death(ServerPlayer player, DamageSource source) {
        try {
            death0(player, source);
        } catch (RuntimeException failure) {
            failed("death", failure);
        }
    }

    private static void death0(ServerPlayer player, DamageSource source) {
        if (!recording() || !participant(player)) return;
        var rec = rec(player);
        rec.breakNext = true;
        rec.respawn = true;
        String type;
        try {
            type = source.typeHolder().getRegisteredName();
        } catch (RuntimeException failure) {
            type = source.getMsgId();
        }
        var killer = source.getEntity();
        rec.detail(DETAIL_DEATHS, killer != null && killer != player
            ? BuiltInRegistries.ENTITY_TYPE.getKey(killer.getType()).toString() : type, 1);
        event(player, "DEATH", null, type, 0, rec.name + " " + ItogiText.death(source));
    }

    static void quest(ServerPlayer player, String questId, String questName, int coins) {
        try {
            quest0(player, questId, questName, coins);
        } catch (RuntimeException failure) {
            failed("quest", failure);
        }
    }

    private static void quest0(ServerPlayer player, String questId, String questName, int coins) {
        if (!recording() || !participant(player)) return;
        var rec = rec(player);
        rec.quests++;
        rec.coins += Math.max(0, coins);
        coinGain(player, coins, "quest", questName);
        event(player, "QUEST", null, questId, Math.max(0, coins), rec.name + " выполнил «" + questName + "»");
    }

    /** Bingo reward or operator gift: only the coin history, the quest counters are not touched. */
    static void coins(ServerPlayer player, int amount, String kind, String label) {
        try {
            if (!recording() || !participant(player) || amount <= 0) return;
            rec(player).coins += amount;
            coinGain(player, amount, kind, label);
        } catch (RuntimeException failure) {
            failed("coins", failure);
        }
    }

    /** A shop purchase: a negative row in the coin ledger, labelled with the product name. */
    static void spent(ServerPlayer player, int price, String productId) {
        try {
            if (!recording() || !participant(player) || price <= 0) return;
            String label = productId;
            var cosmetic = Cosmetic.byId(productId);
            var service = ShopService.byId(productId);
            var catalog = ServerCatalog.product(productId);
            if (cosmetic != null) label = cosmetic.name;
            else if (service != null) label = service.title;
            else if (catalog != null) label = catalog.title();
            coinGain(player, -price, "shop", label);
        } catch (RuntimeException failure) {
            failed("spent", failure);
        }
    }

    private static void coinGain(ServerPlayer player, int amount, String kind, String label) {
        if (amount == 0) return;
        Integer after = null;
        try {
            var account = QuestsMod.session(player).account;
            if (account != null) after = account.coins();
        } catch (RuntimeException unknown) {
            // balance stays unknown
        }
        coinLog.add(new ItogiData.CoinGain(time(), player.getUUID(), amount, kind, label, after));
    }

    /** Shop or event teleport: always starts a new track segment, logs a TELEPORT event when the reason is known. */
    static void teleported(ServerPlayer player, String reason) {
        try {
            teleported0(player, reason);
        } catch (RuntimeException failure) {
            failed("teleported", failure);
        }
    }

    private static void teleported0(ServerPlayer player, String reason) {
        if (!recording() || !participant(player)) return;
        var rec = rec(player);
        rec.breakNext = true;
        if (reason != null) {
            rec.namedTeleportTick = nowTick;
            event(player, "TELEPORT", null, "", 0, rec.name + " · " + reason);
        }
    }

    /** LEAVE event when a participant disconnects mid-match; a later JOIN means they came back. */
    static void left(ServerPlayer player) {
        try {
            left0(player);
        } catch (RuntimeException failure) {
            failed("left", failure);
        }
    }

    private static void left0(ServerPlayer player) {
        if (!recording()) return;
        var rec = players.get(player.getUUID());
        if (rec != null && !rec.away) leave(rec);
    }

    private static void leave(Rec rec) {
        rec.away = true;
        rec.breakNext = true;
        if (++rec.presenceEvents > MAX_PRESENCE_EVENTS) return;
        add(new ItogiData.Event(time(), "LEAVE", rec.id, null, rec.lastDimension == null ? "" : rec.lastDimension,
            rec.lastX, rec.lastY, rec.lastZ, "", 0, rec.name + " вышел"));
    }

    static void sabotage(ServerPlayer buyer, ServerPlayer victim, String shopId, String title, int price) {
        try {
            sabotage0(buyer, victim, shopId, title, price);
        } catch (RuntimeException failure) {
            failed("sabotage", failure);
        }
    }

    private static void sabotage0(ServerPlayer buyer, ServerPlayer victim, String shopId, String title, int price) {
        if (!recording() || !participant(buyer)) return;
        var rec = rec(buyer);
        String text = rec.name + " · «" + title + "»" + (victim == null ? " · всем" : " · " + victim.getGameProfile().name());
        event(buyer, "SABOTAGE", victim == null ? null : victim.getUUID(), shopId, price, text);
    }

    static void scan(ServerPlayer buyer, String shopId, String found, int price) {
        try {
            scan0(buyer, shopId, found, price);
        } catch (RuntimeException failure) {
            failed("scan", failure);
        }
    }

    private static void scan0(ServerPlayer buyer, String shopId, String found, int price) {
        if (!recording() || !participant(buyer)) return;
        var rec = rec(buyer);
        event(buyer, "SCAN", null, shopId, price, rec.name + " нашёл: " + found);
    }

    // ---- finishing ----

    /** Player stats in contract units: blocks, HP, with the track length as fallback distance. */
    private static TreeMap<String, Long> finalStats(Rec rec) {
        var stats = new TreeMap<String, Long>();
        if (rec == null) return stats;
        rec.stats.forEach((key, value) -> {
            if (CENTIMETRES.contains(key)) stats.put(key, Math.round(value / 100.0));
            else if (key.equals(Stat.DAMAGE_TAKEN)) stats.put(key, Math.round(value / 10.0));
            else stats.put(key, value);
        });
        long track = Math.round(rec.segments.stream().mapToDouble(Segment::length).sum());
        if (stats.getOrDefault(Stat.DISTANCE, 0L) == 0L && track > 0) {
            // No movement stats arrived (moved by teleports, vehicles the stats miss, bots): use the recorded path.
            stats.put(Stat.DISTANCE, track);
            if (stats.getOrDefault(Stat.WALK, 0L) == 0L) stats.put(Stat.WALK, track);
        }
        stats.put(Stat.CHUNKS, (long) rec.chunks);
        stats.put(Stat.FARTHEST, rec.farthestSq < 0 ? 0L : (long) Math.sqrt(rec.farthestSq));
        stats.put(Stat.COINS, (long) rec.coins);
        stats.put(Stat.QUESTS, (long) rec.quests);
        return stats;
    }

    /** Builds the finished match. Returns null when nothing was recorded for this game. */
    static ItogiData.Match finish(String finishedGame, RoundSource.FinalResult result, String mode) {
        if (!finishedGame.equals(game) || server == null) return null;
        ItogiArchive.markRecording("");
        if (partial) {
            QuestsMod.LOG.warn("Not archiving Bingo match {}: it began before this server start", finishedGame);
            reset();
            return null;
        }
        var source = QuestsMod.ROUNDS.source();
        if (source != null) pollBingo();
        // Finish the terrain that is still queued; visited chunks and loaded ring chunks only, at most MAX_CHUNKS.
        terrain.tick(server, ItogiTerrain.FINISH_BUDGET_NANOS);
        int duration = time();
        Map<String, RoundSource.Team> bingoTeams = new LinkedHashMap<>();
        if (source != null) for (var team : source.allTeams()) bingoTeams.put(team.id(), team);
        var participants = new LinkedHashSet<UUID>(players.keySet());
        participants.addAll(result.participants());

        var playerList = new ArrayList<ItogiData.Player>();
        int order = 0;
        for (UUID id : participants) {
            var rec = players.get(id);
            var label = result.labels().get(id);
            String name = rec != null ? rec.name : label != null ? label.name() : id.toString().substring(0, 8);
            var team = bingoTeams.values().stream().filter(entry -> entry.members().contains(id)).findFirst().orElse(null);
            if (team == null) team = QuestsMod.ROUNDS.team(id);
            if (team != null) bingoTeams.putIfAbsent(team.id(), team);
            int cellCount = result.cells().getOrDefault(id, 0);
            var stats = finalStats(rec);
            stats.put(Stat.CELLS, (long) cellCount);
            for (String key : ALWAYS) stats.putIfAbsent(key, 0L);
            int color = ItogiData.PALETTE[order % ItogiData.PALETTE.length];
            order++;
            playerList.add(new ItogiData.Player(id, name, color, team == null ? "" : team.id(),
                result.places().getOrDefault(id, 0), cellCount, rec == null ? 0 : rec.coins,
                rec == null || rec.farthestSq < 0 ? spawnX : rec.farX, rec == null || rec.farthestSq < 0 ? spawnZ : rec.farZ, stats,
                rec == null ? Map.of() : rec.topDetail()));
        }

        var teams = new ArrayList<ItogiData.Team>();
        Map<String, Integer> finalCells = source == null ? teamCells : source.teamCells();
        for (var team : bingoTeams.values()) {
            var members = playerList.stream().filter(player -> player.teamId().equals(team.id())).toList();
            if (members.isEmpty()) continue;
            var sums = new TreeMap<String, Long>();
            for (String key : ALWAYS) sums.put(key, 0L);
            for (var member : members) {
                member.stats().forEach((key, value) -> {
                    if (key.equals(Stat.FARTHEST)) sums.merge(key, value, Math::max);
                    else sums.merge(key, value, Long::sum);
                });
            }
            int place = members.stream().mapToInt(ItogiData.Player::place).filter(value -> value > 0).min().orElse(0);
            int teamCellCount = finalCells.getOrDefault(team.id(), members.stream().mapToInt(ItogiData.Player::cells).sum());
            sums.put(Stat.CELLS, (long) teamCellCount);
            int color = team.color() == null ? members.getFirst().color() : team.color();
            teams.add(new ItogiData.Team(team.id(), teamName(team.id(), team.color()), color, place, teamCellCount,
                members.stream().map(ItogiData.Player::id).toList(), sums));
        }

        for (var entry : finalCells.entrySet()) racePoint(entry.getKey(), duration, entry.getValue(), true);
        var winner = teams.stream().filter(team -> team.place() == 1).findFirst().orElse(null);
        add(new ItogiData.Event(duration, "FINISH", winner == null || winner.members().isEmpty() ? null : winner.members().getFirst(),
            null, "", 0, 0, 0, winner == null ? "" : winner.id(), 0,
            winner == null ? "Матч окончен" : winner.name() + " победила"));

        var tracks = new ArrayList<ItogiData.Track>();
        for (var rec : players.values()) {
            for (var segment : rec.segments) {
                if (segment.t.isEmpty()) continue;
                tracks.add(new ItogiData.Track(rec.id, segment.dimension, segment.t.toIntArray(), segment.x.toIntArray(),
                    segment.y.toIntArray(), segment.z.toIntArray()));
            }
        }
        // null (not an empty list) when Bingo gave no card, so the all-time cell statistics skip this match.
        List<ItogiData.Cell> cellList = cells.isEmpty() ? null : cells.values().stream()
            .map(cell -> new ItogiData.Cell(cell.item, List.copyOf(cell.teams), cell.first, cell.first == null ? -1 : cell.t,
                source == null ? BingoObjectivePool.label(server, cell.objective, cell.item)
                    : source.label(server, cell.objective, cell.item))).toList();
        var match = new ItogiData.Match(game, startedAt, duration, source == null ? "" : source.goal(), mode, result.completed(),
            spawnX, spawnZ, List.copyOf(teams), List.copyOf(playerList), List.copyOf(tracks), List.copyOf(chunks.values()),
            List.copyOf(events), List.copyOf(race), terrain.chunks(), cellList, coinLog.isEmpty() ? null : List.copyOf(coinLog));
        reset();
        return match;
    }

    private static final Map<Integer, String> TEAM_NAMES = new HashMap<>();
    static {
        Object[][] names = {
            {TextColor.RED, "Красная"}, {TextColor.BLUE, "Синяя"}, {TextColor.GREEN, "Зелёная"}, {TextColor.YELLOW, "Жёлтая"},
            {TextColor.AQUA, "Водная"}, {TextColor.DARK_AQUA, "Бирюзовая"}, {TextColor.LIGHT_PURPLE, "Розовая"},
            {TextColor.DARK_PURPLE, "Фиолетовая"}, {TextColor.GOLD, "Рыжая"}, {TextColor.DARK_RED, "Бордовая"},
            {TextColor.DARK_BLUE, "Тёмно-синяя"}, {TextColor.DARK_GREEN, "Тёмно-зелёная"}, {TextColor.WHITE, "Белая"},
            {TextColor.GRAY, "Серая"}, {TextColor.DARK_GRAY, "Тёмно-серая"}, {TextColor.BLACK, "Чёрная"}};
        for (var pair : names) TEAM_NAMES.put(((TextColor) pair[0]).getValue(), (String) pair[1]);
    }

    /** Russian team name as the Bingo sidebar shows it (Bingo's own ru_ru.json), else from the team colour. */
    static String teamName(String id, Integer color) {
        var source = QuestsMod.ROUNDS.source();
        String name = source == null ? ItogiText.bingoTeam(id) : source.teamLabel(id);
        if (name != null) return name;
        name = color == null ? null : TEAM_NAMES.get(color);
        if (name != null) return name;
        return id.isEmpty() ? "Команда" : "Команда " + id;
    }

    static String entityName(Entity entity) {
        return ItogiText.entity(BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).getPath());
    }

    static ServerLevel overworld() {
        return server == null ? null : server.overworld();
    }
}
