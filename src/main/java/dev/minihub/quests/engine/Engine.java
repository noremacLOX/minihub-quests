package dev.minihub.quests.engine;

import dev.minihub.quests.BingoCommands;
import dev.minihub.quests.EngineBridge;
import dev.minihub.questwire.CardMix;
import dev.minihub.questwire.EngineWire;
import dev.minihub.questwire.MatchModes;
import dev.minihub.questwire.StarterKit;
import java.io.Closeable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stat;
import net.minecraft.stats.StatType;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.clock.ClockTimeMarkers;
import net.minecraft.world.clock.WorldClocks;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.LevelData;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Our own Bingo engine ("Bingo Night"): lobby, teams, card, match area, captures, win and return to the lobby.
 * It runs only when {@link #active()}: engine.json mode "own", or "auto" (default) while the Bingo mod is not installed.
 * The quest mod sees it through EngineRoundSource, add-ons through {@link #view()} and {@link EngineListener}.
 * <p>
 * Ownership: the engine acts ONLY on lobby players ({@link #inLobby(ServerPlayer)}: within lobbyRadius of the lobby spot,
 * not creative or spectator, not on a running roster) and on the roster of the current match from COUNTDOWN until each
 * member is sent back to the lobby. Every other player on the server (hub, other modes) is never touched.
 */
public final class Engine {
    public static final Logger LOG = LoggerFactory.getLogger("MiniHub Quests");
    private static final String BINGO_MOD = "yet-another-minecraft-bingo";
    private static final int CHECK_TICKS = 10, EMPTY_END_TICKS = 5 * 60 * 20, FEED_KEEP = 200;

    public enum Phase {
        LOBBY("Лобби"), STARTING("Подготовка"), COUNTDOWN("Отсчёт"), LIVE("Матч идёт"), OVER("Матч окончен");

        public final String label;

        Phase(String label) { this.label = label; }
    }

    /** Final result of a match for the quest mod (prizes, results archive). Empty and completed=false when stopped. */
    public record Result(Map<UUID, Integer> places, Map<UUID, Integer> cells, Set<UUID> participants,
                         Map<UUID, String> names, Map<UUID, Integer> colors, boolean completed) {}

    private static boolean active;
    /** The Bingo mod is installed: it owns /bingo, /join and /leave, ours stay under /bn. */
    private static boolean bingoMod;
    private static EngineConfig config = new EngineConfig();
    private static CellPool pool;
    private static Draft draft;
    private record Draft(String difficulty, String mix, int maxTasks, String kit, long seed, List<CellPool.Def> cells) {}
    private static MinecraftServer server;
    private static Phase phase = Phase.LOBBY;
    private static long now, phaseTick, lastBroadcast = Long.MIN_VALUE / 2, emptySince = -1, lastFailure = Long.MIN_VALUE / 2;
    private static Match match;
    private static SpawnSearch search;
    private static boolean dirty = true, viewDirty = true;
    private static MatchView view = MatchView.EMPTY;
    private static final Random RANDOM = new Random();
    /** Increases with every capture: the tie-break after lines and cells (earlier capture ranks higher). */
    private static long captureSeq;
    private static final List<EngineListener> LISTENERS = new CopyOnWriteArrayList<>();
    private static final List<Consumer<String>> END_LISTENERS = new CopyOnWriteArrayList<>();
    /** Lobby players who marked themselves ready (ACTION_READY); cleared when a match starts or all go back to the lobby. */
    private static final Set<UUID> ready = new LinkedHashSet<>();
    /** Options shown to clients in the lobby payload (raw EngineConfig values). */
    private static final List<String> LOBBY_OPTIONS = List.of("goalLines", "goalCells", "kit", "playMode", "fullCard", "lockout", "timeLimitMin", "difficulty",
        "teamSize", "spawnDistance", "maxTasks", "countdownSec", "cardMix", "winGoal");

    private Engine() {}

    // ---------------------------------------------------------------- lifecycle

    /** Mod init: decides once whether the engine runs, then registers payloads, events and commands. */
    public static void register() {
        EngineWire.register();
        config = EngineConfig.load();
        boolean bingo = FabricLoader.getInstance().isModLoaded(BINGO_MOD);
        bingoMod = bingo;
        active = config.mode.equals("own") || config.mode.equals("auto") && !bingo;
        LOG.info("Bingo Night engine is {} (mode {}, Bingo mod {})", active ? "ON" : "off", config.mode,
            bingo ? "installed" : "absent");
        if (!active) return;
        PlainDisplay.register();
        ServerPlayNetworking.registerGlobalReceiver(EngineWire.Action.TYPE, (payload, context) -> action(context.player(), payload));
        ServerPlayConnectionEvents.JOIN.register((handler, sender, srv) -> joined(handler.player));
        ServerPlayConnectionEvents.DISCONNECT.register((handler, srv) -> {
            ready.remove(handler.player.getUUID());
            changed();
        });
        ServerPlayerEvents.AFTER_RESPAWN.register((oldPlayer, newPlayer, alive) -> respawned(newPlayer));
        // Only our own players are protected; void and /kill still go through so nobody falls forever.
        ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) ->
            !(entity instanceof ServerPlayer player) || source.is(DamageTypeTags.BYPASSES_INVULNERABILITY) || !shielded(player));
        // The scoreboard is loaded with the worlds, after SERVER_STARTING.
        ServerLifecycleEvents.SERVER_STARTED.register(srv -> {
            EngineTeams.reset(srv);
            changed();
        });
        ServerLifecycleEvents.END_DATA_PACK_RELOAD.register((srv, resources, success) -> {
            if (!success) return;
            pool = CellPool.load(srv);
            draft = null;
            if (match != null) for (var slot : match.cells) resolve(slot);
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(srv -> shutdown());
        // Commands: BingoCommands (quest mod) builds the whole tree and asks EngineCommands for the engine branches.
    }

    /** Server start (before the quest rounds load): config, cell pool, fresh lobby. */
    public static void load(MinecraftServer current) {
        server = current;
        if (!active) return;
        config = EngineConfig.load();
        pool = CellPool.load(current);
        draft = null;
        phase = Phase.LOBBY;
        match = null;
        search = null;
        emptySince = -1;
        changed();
    }

    private static void shutdown() {
        if (search != null) search.release();
        search = null;
    }

    public static void tick(MinecraftServer current) {
        if (!active) return;
        server = current;
        try {
            tick0();
        } catch (RuntimeException failure) {
            if (now - lastFailure > 1200) LOG.error("Bingo Night engine tick failed (muted for a minute)", failure);
            lastFailure = now;
        }
    }

    private static void tick0() {
        now++;
        long inPhase = now - phaseTick;
        if (now % 20 == 0) lobbyCare();
        switch (phase) {
            case LOBBY -> {}
            case STARTING -> {
                if (search != null && search.tick()) {
                    if (search.failed()) {
                        abortStart("Не нашлось безопасных мест старта. Попробуйте запустить матч ещё раз.");
                    } else {
                        countdown(search.spots());
                    }
                }
            }
            case COUNTDOWN -> {
                hold();
                long total = config.countdownSec * 20L;
                if (inPhase >= total) live();
                else if (inPhase % 20 == 0) overlayAll(Component.literal("Старт через " + ((total - inPhase + 19) / 20))
                    .withStyle(ChatFormatting.GOLD));
            }
            case LIVE -> {
                if (match.paused) match.liveTick++;
                else if (inPhase >= 20 && inPhase % CHECK_TICKS == 0) check();
                if (phase == Phase.LIVE && now % 20 == 0) {
                    if (!match.paused && match.refillKit) refillKits();
                    emptyCheck();
                }
            }
            case OVER -> {
                if (inPhase >= config.overSec * 20L) toLobby();
            }
        }
        if (phase != Phase.LOBBY && now % 20 == 0) viewDirty = true;
        if (!LISTENERS.isEmpty()) {
            var current = view();
            for (var listener : LISTENERS) listener.tick(server, current);
        }
        broadcast();
    }

    private static void setPhase(Phase next) {
        Phase from = phase;
        phase = next;
        phaseTick = now;
        changed();
        for (var listener : LISTENERS) listener.phaseChanged(server, from, next);
    }

    private static void changed() {
        dirty = true;
        viewDirty = true;
    }

    // ---------------------------------------------------------------- public API for add-ons

    public static boolean active() { return active; }

    /** True when "/bingo" (and the /join, /leave aliases) belong to us: engine on and the Bingo mod absent. */
    public static boolean ownsBingoRoot() { return active && !bingoMod; }

    public static Phase phase() { return phase; }

    public static String matchQuestMode() {
        return phase != Phase.LOBBY && match != null ? match.questMode : "";
    }

    public static String matchEventTemplate() {
        return phase == Phase.LIVE && match != null ? match.eventTemplate : "";
    }

    public static boolean usesEventTemplate(String id) {
        return config != null && (id.equals(config.eventTemplate)
            || config.modeTemplates.stream().anyMatch(template -> id.equals(template.events())));
    }

    public static void addListener(EngineListener listener) { LISTENERS.add(listener); }

    /** True when the player runs our HUD (it receives the full state). Others need the chest card, boss bar, action bar. */
    public static boolean hasClientMod(ServerPlayer player) {
        return ServerPlayNetworking.canSend(player, EngineWire.State.TYPE);
    }

    /**
     * A lobby player: engine active, within lobbyRadius (horizontal) of the lobby spot in the lobby level, not in creative
     * or spectator mode, and not on the roster of a running match. The shop and auras treat him as being in the lobby.
     */
    public static boolean inLobby(ServerPlayer player) {
        if (!active || server == null || player.gameMode() == GameType.CREATIVE || player.gameMode() == GameType.SPECTATOR) return false;
        return !onRoster(player.getUUID()) && inLobby(player.level().dimension(), player.position());
    }

    /** True when the position lies in the lobby area (lobby level, within lobbyRadius of the lobby spot), engine active. */
    public static boolean inLobby(ResourceKey<Level> dimension, Vec3 pos) {
        if (!active || server == null) return false;
        var level = lobbyLevel();
        if (!level.dimension().equals(dimension)) return false;
        var spot = lobbyPos(level);
        double dx = pos.x() - spot.x(), dz = pos.z() - spot.z();
        return dx * dx + dz * dz <= (double) config.lobbyRadius * config.lobbyRadius;
    }

    /** On a team of the current match from COUNTDOWN until the match returns to the lobby. */
    public static boolean onRoster(UUID player) {
        return match != null && (phase == Phase.COUNTDOWN || phase == Phase.LIVE || phase == Phase.OVER)
            && match.sideOf(player) != null;
    }

    /** Who hears the engine: online roster members plus the lobby players. */
    static List<ServerPlayer> audience() {
        var list = new ArrayList<ServerPlayer>();
        if (server == null) return list;
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (onRoster(player.getUUID()) || inLobby(player)) list.add(player);
        }
        return list;
    }

    private static List<ServerPlayer> lobbyPlayers() {
        return server == null ? List.of() : server.getPlayerList().getPlayers().stream().filter(Engine::inLobby).toList();
    }

    /** Damage is cancelled only for lobby players and for roster members during COUNTDOWN and OVER. */
    private static boolean shielded(ServerPlayer player) {
        if (!active || server == null) return false;
        if ((phase == Phase.COUNTDOWN || phase == Phase.OVER) && onRoster(player.getUUID())) return true;
        return inLobby(player);
    }

    /** Team of the player in the current lobby or match, null when he has none. */
    public static MatchView.TeamView teamOf(UUID player) { return view().teamOf(player); }

    /** Cells of the current card (empty in the lobby). */
    public static List<MatchView.CellView> cells() { return view().cells(); }

    /** Centre of the current (or last) match area in the overworld, null before the first match. */
    public static BlockPos matchCentre() { return match == null ? null : match.centre; }

    public static String goalText() { return match != null && phase != Phase.LOBBY ? match.goal : config.goalText(); }

    public static MatchView view() {
        if (viewDirty || view == null) {
            viewDirty = false;
            view = buildView();
        }
        return view;
    }

    /** Display name of a cell: its own Russian name, else the item's (translated by the client), with the amount. */
    public static Component cellName(MatchView.CellView cell) {
        var def = def(cell.id());
        return def == null ? Component.literal(cell.id()) : name(def);
    }

    public static ItemStack cellIcon(MatchView.CellView cell) {
        var item = item(cell.itemId());
        return item == null ? new ItemStack(Items.BOOK) : new ItemStack(item, Math.clamp(cell.count(), 1, 64));
    }

    /** /join for menus. Returns a Russian error, or null on success. */
    public static String join(ServerPlayer player, String team) {
        if (!inLobby(player)) return "Сначала зайди в лобби Бинго: " + BingoCommands.root();
        if (phase != Phase.LOBBY) return "Команду можно выбрать, когда закончится текущий матч.";
        var preset = TeamPreset.byKey(team);
        if (preset == null) {
            return "Нет команды «" + team + "». Цвета: "
                + String.join(", ", java.util.Arrays.stream(TeamPreset.values()).map(value -> value.key).toList()) + ".";
        }
        if (EngineTeams.of(player.getUUID()) == preset) return null;
        long seated = lobbyPlayers().stream().filter(member -> EngineTeams.of(member.getUUID()) == preset).count();
        if (seated >= config.teamSize) return "В этой команде нет свободных мест. Выбери другую команду.";
        EngineTeams.put(server, player, preset);
        chatAll(Component.literal(player.getGameProfile().name() + " играет за ").append(team(preset)));
        changed();
        return null;
    }

    public static String leave(ServerPlayer player) {
        if (phase != Phase.LOBBY) return "Выйти из команды можно только в лобби.";
        if (EngineTeams.of(player.getUUID()) == null) return "Ты не в команде.";
        EngineTeams.remove(server, player.getUUID());
        chatAll(Component.literal(player.getGameProfile().name() + " вышел из команды").withStyle(ChatFormatting.GRAY));
        changed();
        return null;
    }

    /** Starts a match from the lobby. Returns a Russian error, or null when the start began. */
    private static Draft draft(boolean reroll) {
        if (pool == null) return null;
        if (!reroll && draft != null && draft.difficulty().equals(config.difficulty) && draft.maxTasks() == config.maxTasks
            && draft.mix().equals(config.cardMix) && draft.kit().equals(config.kit)) return draft;
        var next = makeDraft();
        if (next != null) draft = next;
        return next;
    }

    private static Draft makeDraft() {
        if (pool == null) return null;
        var startingItems = new HashMap<String, Integer>();
        boolean refill = StarterKit.repeats(config.kit);
        for (var slot : StarterKit.decode(config.kit)) {
            int amount = refill ? Integer.MAX_VALUE : slot.count();
            startingItems.put(slot.item().id(), amount);
            startingItems.put("minecraft:" + slot.item().id(), amount);
        }
        long seed = RANDOM.nextLong();
        var cells = pool.deal(new Random(seed), config.difficulty, CardMix.parse(config.cardMix), config.maxTasks, startingItems);
        return cells == null ? null : new Draft(config.difficulty, config.cardMix, config.maxTasks, config.kit, seed, cells);
    }

    static String reroll(ServerPlayer player) {
        if (phase != Phase.LOBBY) return "Карточку можно менять только до старта.";
        if (player != null && !inLobby(player)) return "Зайди в лобби Бинго.";
        if (draft(true) == null) return "Из пула не собрать карточку.";
        ready.clear();
        changed();
        return null;
    }

    public static String startMatch() {
        if (!active || server == null) return "Движок Бинго выключен.";
        if (phase != Phase.LOBBY) return "Матч уже идёт.";
        if (pool == null || pool.size() < CellPool.CARD) return "В пуле меньше " + CellPool.CARD + " клеток.";
        // The draft: the lobby players right now (creative and spectator never, even with a picked team).
        var players = lobbyPlayers();
        if (players.isEmpty()) return "В лобби Бинго нет игроков для матча.";
        int capacity = EngineTeams.capacity(config.teamSize);
        if (players.size() > capacity)
            return "Для " + players.size() + " игроков доступно только " + capacity + " мест. Увеличь максимум игроков в команде.";
        var chosen = draft(false);
        if (chosen == null) return "Из пула не собрать карточку на " + CellPool.CARD + " клеток.";
        var deal = chosen.cells();
        long seed = chosen.seed();
        var random = new Random(seed);
        EngineTeams.form(server, players, config.teamSize, random);
        var playing = EngineTeams.playing();
        if (playing.isEmpty()) return "Нет команд для матча.";
        int number = config.matchCounter;
        BlockPos centre = null;
        for (int attempt = 0; attempt < 64 && centre == null; attempt++) {
            number++;
            centre = area(number);
        }
        if (centre == null) centre = spiralPoint(number);
        config.matchCounter = number;
        config.save();
        var next = new Match(seed, number, centre, config);
        for (int i = 0; i < deal.size(); i++) next.cells.add(resolve(new Match.Slot(i, deal.get(i))));
        for (TeamPreset preset : playing) {
            var side = new Match.Side(preset);
            for (UUID id : EngineTeams.members(preset)) {
                side.members.add(id);
                side.names.put(id, EngineTeams.name(id));
            }
            next.teams.add(side);
        }
        match = next;
        draft = null;
        ready.clear();
        search = new SpawnSearch(server.overworld(), centre, config.spawnDistance, next.teams.size(), random);
        setPhase(Phase.STARTING);
        chatAll(Component.literal("Матч №" + number + " · ищем места старта...").withStyle(ChatFormatting.GOLD));
        return null;
    }

    static String pause(boolean on) {
        if (phase != Phase.LIVE || match == null) return "Матч не идёт.";
        if (match.paused == on) return on ? "Таймер уже на паузе." : "Таймер уже идёт.";
        match.paused = on;
        String message = on ? "Таймер и проверка клеток на паузе. Мир продолжает работать." : "Матч продолжается.";
        chatAll(Component.literal(message).withStyle(ChatFormatting.GOLD));
        feed("", message, "");
        changed();
        return null;
    }

    static String extend(int minutes) {
        if (phase != Phase.LIVE || match == null) return "Матч не идёт.";
        if (minutes != 5 && minutes != 10 && minutes != 15) return "Выбери 5, 10 или 15 минут.";
        int limit = Math.max(elapsed(), match.timeLimitSec);
        if (limit > 36000 - minutes * 60) return "Лимит матча уже достигнут.";
        match.timeLimitSec = limit + minutes * 60;
        String text = "Добавлено " + minutes + " мин · осталось " + (match.timeLimitSec - elapsed() + 59) / 60 + " мин";
        chatAll(Component.literal(text).withStyle(ChatFormatting.GOLD));
        feed("", text, "");
        changed();
        return null;
    }

    static String finishNow() {
        if (phase != Phase.LIVE || match == null) return "Матч не идёт.";
        end(null, true, "Ведущий завершил матч. Итоги по текущему счёту.");
        return null;
    }

    static String again() {
        if (phase != Phase.OVER || match == null) return "Повтор доступен сразу после матча.";
        toLobby();
        return startMatch();
    }

    /** Stops the match without a winner (STARTING and COUNTDOWN return to the lobby at once). */
    public static String stopMatch() {
        switch (phase) {
            case STARTING -> abortStart("Матч отменён.");
            case COUNTDOWN -> {
                chatAll(Component.literal("Матч отменён.").withStyle(ChatFormatting.RED));
                toLobby();
            }
            case LIVE -> end(null, false, "Матч остановлен без победителя.");
            default -> {
                return "Матч не идёт.";
            }
        }
        return null;
    }

    /** Back to the lobby from any phase (a live match is stopped without a winner first). */
    public static String backToLobby() {
        if (phase == Phase.LOBBY) return "Все уже в лобби.";
        ready.clear();
        if (phase == Phase.LIVE) end(null, false, "Матч остановлен без победителя.");
        if (phase == Phase.STARTING) abortStart("Матч отменён.");
        else toLobby();
        return null;
    }

    // ---------------------------------------------------------------- quest mod bridge (EngineRoundSource)

    /** Result of a finished match; null while it runs; a stopped (empty) result for ids this engine does not know. */
    public static Result result(String matchId) {
        if (match != null && match.id.equals(matchId)) return match.result;
        return new Result(Map.of(), Map.of(), Set.of(), Map.of(), Map.of(), false);
    }

    public static Closeable onMatchEnded(Consumer<String> listener) {
        END_LISTENERS.add(listener);
        return () -> END_LISTENERS.remove(listener);
    }

    /** Singular feminine Russian team name for the results ("Красная"), null for unknown keys. */
    public static String teamResultName(String key) {
        var preset = TeamPreset.byKey(key);
        return preset == null ? null : preset.itogi;
    }

    /** Card cell (current match first, then the pool) by id, null when unknown. */
    public static MatchView.CellView cell(String id) {
        for (var cell : view().cells()) if (cell.id().equals(id)) return cell;
        var def = def(id);
        return def == null ? null : new MatchView.CellView(-1, def.id(), def.kind(), def.iconId(), def.items(), amount(def),
            def.name(), def.lore(), List.of(), "", Map.of());
    }

    // ---------------------------------------------------------------- phases

    private static void abortStart(String reason) {
        if (search != null) search.release();
        search = null;
        setPhase(Phase.LOBBY);
        chatAll(Component.literal(reason).withStyle(ChatFormatting.RED));
    }

    private static void countdown(List<BlockPos> spots) {
        // Drafted players who left the lobby (or went creative/spectator) while the starts were searched are dropped.
        for (var side : match.teams) {
            for (UUID id : List.copyOf(side.members)) {
                var player = server.getPlayerList().getPlayer(id);
                if (player != null && !inLobby(player)) {
                    side.members.remove(id);
                    side.names.remove(id);
                    EngineTeams.remove(server, id);
                }
            }
        }
        match.teams.removeIf(side -> side.members.isEmpty());
        if (match.teams.isEmpty()) {
            abortStart("Все игроки ушли из лобби, матч отменён.");
            return;
        }
        for (int i = 0; i < match.teams.size(); i++) match.teams.get(i).start = spots.get(i);
        setPhase(Phase.COUNTDOWN);
        for (var side : match.teams) config.pendingReturn.addAll(side.members);
        config.save();
        for (var side : match.teams) {
            for (UUID id : side.members) {
                var player = server.getPlayerList().getPlayer(id);
                if (player == null) continue;
                if (player.gameMode() != GameType.ADVENTURE) player.setGameMode(GameType.ADVENTURE);
                toStart(player, side);
            }
        }
        var line = Component.literal("Команды на местах. Цель: " + match.goal + (match.lockout ? " · Локаут" : ""));
        if (match.timeLimitSec > 0) line.append(" · " + match.timeLimitSec / 60 + " мин");
        chatAll(line.withStyle(ChatFormatting.GOLD));
    }

    private static void hold() {
        for (var side : match.teams) {
            if (side.start == null) continue;
            for (UUID id : side.members) {
                var player = server.getPlayerList().getPlayer(id);
                if (player == null) continue;
                var start = Vec3.atBottomCenterOf(side.start);
                if (player.level() != server.overworld() || player.position().distanceToSqr(start) > 2.25) toStart(player, side);
            }
        }
    }

    private static void live() {
        match.liveTick = now;
        match.everLive = true;
        setPhase(Phase.LIVE);
        morning();
        for (var side : match.teams) {
            for (UUID id : side.members) {
                var player = server.getPlayerList().getPlayer(id);
                if (player != null) prepare(player, side, false);
            }
        }
        chatAll(Component.literal("Матч начался! Цель: " + match.goal + (match.lockout ? " · Локаут" : ""))
            .withStyle(ChatFormatting.GREEN, ChatFormatting.BOLD));
        feed("", "Матч начался", "");
    }

    /** Sets a player up for the live match (also for players who come back after the start). */
    private static void prepare(ServerPlayer player, Match.Side side, boolean move) {
        if (move) toStart(player, side);
        player.setGameMode(GameType.SURVIVAL);
        resetBody(player, true);
        for (var slot : match.kit) {
            Item entry = item("minecraft:" + slot.item().id());
            if (entry != null) player.getInventory().add(new ItemStack(entry, slot.count()));
        }
        player.setRespawnPosition(new ServerPlayer.RespawnConfig(
            LevelData.RespawnData.of(Level.OVERWORLD, side.start, yawTo(side.start, match.centre), 0), true), false);
        revokeCard(player);
        match.baselines.put(player.getUUID(), baseline(player));
        match.prepared.add(player.getUUID());
        if (config.pendingWipe.add(player.getUUID())) config.save();
    }

    /** Wipes inventory, XP and effects; the ender chest only at the match start (prepare). */
    private static void resetBody(ServerPlayer player, boolean enderChest) {
        player.getInventory().clearContent();
        if (enderChest) player.getEnderChestInventory().clearContent();
        player.containerMenu.setCarried(ItemStack.EMPTY);
        player.setExperienceLevels(0);
        player.setExperiencePoints(0);
        player.removeAllEffects();
        player.setHealth(player.getMaxHealth());
        player.getFoodData().setFoodLevel(20);
        player.getFoodData().setSaturation(5f);
        player.clearFire();
        player.resetFallDistance();
    }

    private static void refillKits() {
        for (var side : match.teams) for (UUID id : side.members) {
            var player = server.getPlayerList().getPlayer(id);
            if (player == null || !player.isAlive() || player.gameMode() != GameType.SURVIVAL || !match.prepared.contains(id)) continue;
            var inventory = player.getInventory();
            for (var slot : match.kit) {
                Item entry = item("minecraft:" + slot.item().id());
                if (entry == null) continue;
                int missing = slot.count() - inventory.countItem(entry);
                if (missing > 0) inventory.add(new ItemStack(entry, missing));
            }
        }
    }

    private static void check() {
        for (var side : match.teams) {
            for (UUID id : side.members) {
                var player = server.getPlayerList().getPlayer(id);
                if (player != null && !match.prepared.contains(id)) {
                    prepare(player, side, true);
                    player.sendSystemMessage(Component.literal("Ты вернулся в матч за ").append(team(side.preset)));
                }
            }
        }
        var order = new ArrayList<>(match.teams);
        Collections.shuffle(order, RANDOM);
        var counts = new HashMap<UUID, Map<Item, Integer>>();
        for (var side : order) {
            var online = new ArrayList<ServerPlayer>();
            for (UUID id : side.members) {
                var player = server.getPlayerList().getPlayer(id);
                if (player != null && player.isAlive() && player.gameMode() == GameType.SURVIVAL) online.add(player);
            }
            if ("inventory".equals(match.mode)) {
                for (var slot : match.cells) {
                    if (slot.def.kind().task() || !slot.captured.contains(side.preset.key)) continue;
                    if (online.stream().anyMatch(player -> satisfied(player, slot, counts))) continue;
                    slot.captured.remove(side.preset.key);
                    slot.capturers.remove(side.preset.key);
                    side.cells--;
                    side.lines = match.lines(side.preset.key);
                    changed();
                }
            }
            if (online.isEmpty()) continue;
            for (var slot : match.cells) {
                if (slot.captured.contains(side.preset.key) || match.lockout && !slot.lockedBy.isEmpty()) continue;
                for (var player : online) {
                    if (satisfied(player, slot, counts)) {
                        if ("consume".equals(match.mode) && !slot.def.kind().task()) {
                            consume(player, slot, inventory(player, counts));
                            counts.remove(player.getUUID());
                        }
                        capture(side, slot, player);
                        break;
                    }
                }
            }
        }
        Match.Side winner = match.teams.stream().filter(match::reached).min(ranking()).orElse(null);
        if (winner != null) {
            end(winner, true, "");
        } else if (match.timeLimitSec > 0 && elapsed() >= match.timeLimitSec) {
            end(null, true, "Время вышло!");
        } else if (match.teams.stream().noneMatch(match::canStillReach)) {
            end(null, true, "Цель больше никому не достижима.");
        }
    }

    private static void emptyCheck() {
        boolean anyone = match.teams.stream().anyMatch(side -> side.members.stream()
            .anyMatch(id -> server.getPlayerList().getPlayer(id) != null));
        if (anyone) {
            emptySince = -1;
        } else if (emptySince < 0) {
            emptySince = now;
        } else if (now - emptySince >= EMPTY_END_TICKS) {
            end(null, false, "Все игроки вышли, матч завершён.");
        }
    }

    private static boolean satisfied(ServerPlayer player, Match.Slot slot, Map<UUID, Map<Item, Integer>> counts) {
        var def = slot.def;
        switch (def.kind()) {
            case ITEM -> {
                return slot.item != null && inventory(player, counts).getOrDefault(slot.item, 0) >= def.count();
            }
            case ANY_OF -> {
                var held = inventory(player, counts);
                for (Item item : slot.items) if (held.getOrDefault(item, 0) >= def.count()) return true;
                return false;
            }
            case STAT -> {
                if (slot.stat == null) return false;
                return player.getStats().getValue(slot.stat) - base(player)[slot.index] >= def.min();
            }
            case ADVANCEMENT -> {
                return slot.advancement != null && player.getAdvancements().getOrStartProgress(slot.advancement).isDone();
            }
            case SCOREBOARD -> {
                return score(player, def) - (managedObjective(def) ? 0 : base(player)[slot.index]) >= def.min();
            }
        }
        return false;
    }

    /** Called only after satisfied(), on the same server tick. Take just one matching alternative. */
    private static void consume(ServerPlayer player, Match.Slot slot, Map<Item, Integer> held) {
        int count = slot.def.count();
        Item type = slot.item != null ? slot.item
            : slot.items.stream().filter(it -> held.getOrDefault(it, 0) >= count).findFirst().orElseThrow();
        var inventory = player.getInventory();
        int remaining = count;
        for (int i = 0; i < inventory.getContainerSize() && remaining > 0; i++) {
            var stack = inventory.getItem(i);
            if (stack.isEmpty() || stack.getItem() != type) continue;
            int amount = Math.min(remaining, stack.getCount());
            inventory.removeItem(i, amount);
            remaining -= amount;
        }
        inventory.setChanged();
    }

    private static Map<Item, Integer> inventory(ServerPlayer player, Map<UUID, Map<Item, Integer>> counts) {
        return counts.computeIfAbsent(player.getUUID(), id -> {
            var held = new HashMap<Item, Integer>();
            var inventory = player.getInventory();
            for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
                var stack = inventory.getItem(slot);
                if (!stack.isEmpty()) held.merge(stack.getItem(), stack.getCount(), Integer::sum);
            }
            return held;
        });
    }

    /** mh_* objectives are zeroed by the quest mod's cell tracker at every match start: no baseline needed. */
    private static boolean managedObjective(CellPool.Def def) { return def.objective().startsWith("mh_"); }

    private static int score(ServerPlayer player, CellPool.Def def) {
        var board = server.getScoreboard();
        var objective = board.getObjective(def.objective());
        if (objective == null) return 0;
        var info = board.getPlayerScoreInfo(player, objective);
        return info == null ? 0 : info.value();
    }

    private static int[] base(ServerPlayer player) {
        return match.baselines.computeIfAbsent(player.getUUID(), id -> baseline(player));
    }

    private static int[] baseline(ServerPlayer player) {
        int[] base = new int[match.cells.size()];
        for (var slot : match.cells) {
            if (slot.def.kind() == CellPool.Kind.STAT && slot.stat != null) base[slot.index] = player.getStats().getValue(slot.stat);
            else if (slot.def.kind() == CellPool.Kind.SCOREBOARD && !managedObjective(slot.def)) base[slot.index] = score(player, slot.def);
        }
        return base;
    }

    private static void revokeCard(ServerPlayer player) {
        for (var slot : match.cells) {
            if (slot.advancement == null) continue;
            var progress = player.getAdvancements().getOrStartProgress(slot.advancement);
            var done = new ArrayList<String>();
            progress.getCompletedCriteria().forEach(done::add);
            for (String criterion : done) player.getAdvancements().revoke(slot.advancement, criterion);
        }
    }

    private static void capture(Match.Side side, Match.Slot slot, ServerPlayer player) {
        String key = side.preset.key;
        slot.captured.add(key);
        slot.capturers.put(key, player.getUUID());
        if (match.lockout) slot.lockedBy = key;
        side.cells++;
        side.lastCapture = ++captureSeq;
        int before = side.lines;
        side.lines = match.lines(key);
        // Reclaiming a dropped item restores the score without replaying rewards and announcements.
        if (!slot.credited.add(key)) {
            changed();
            return;
        }
        var name = name(slot.def);
        chatAll(team(side.preset).append(" закрыли ").append(name.copy().withStyle(ChatFormatting.WHITE))
            .append(Component.literal(" (" + player.getGameProfile().name() + ")").withStyle(ChatFormatting.DARK_GRAY)));
        feed(key, slot.def.name().isBlank() ? "закрыли клетку" : "закрыли «" + slot.def.name() + "»", slot.def.iconId());
        if (side.lines > before) {
            String lines = match.goalCells > 0 ? "" : " (" + side.lines + " из " + match.goalLines + ")";
            chatAll(team(side.preset).append(Component.literal(" собрали линию" + lines).withStyle(ChatFormatting.GOLD)));
            feed(key, "собрали линию" + lines, "");
        }
        changed();
        if (!LISTENERS.isEmpty()) {
            var current = view();
            var teamView = current.team(key);
            var cellView = current.cells().get(slot.index);
            for (var listener : LISTENERS) listener.captured(server, teamView, cellView, player.getUUID());
        }
    }

    /** Lines then cells (cells then lines for a cell goal), then the team whose last capture came first (capture sequence). */
    private static Comparator<Match.Side> ranking() {
        Comparator<Match.Side> lines = Comparator.comparingInt(side -> -side.lines);
        Comparator<Match.Side> cells = Comparator.comparingInt(side -> -side.cells);
        return (match.goalCells > 0 ? cells.thenComparing(lines) : lines.thenComparing(cells))
            .thenComparingLong(side -> side.lastCapture);
    }

    /** Same order as {@link #ranking()} for the views (CardMenu, PlainDisplay). */
    static Comparator<MatchView.TeamView> standings() {
        Comparator<MatchView.TeamView> lines = Comparator.comparingInt(team -> -team.lines());
        Comparator<MatchView.TeamView> cells = Comparator.comparingInt(team -> -team.cells());
        return match != null && match.goalCells > 0 ? cells.thenComparing(lines) : lines.thenComparing(cells);
    }

    private static void end(Match.Side winner, boolean completed, String reason) {
        match.endSecond = elapsed();
        var ranked = new ArrayList<>(match.teams);
        ranked.sort(ranking());
        if (winner != null) {
            ranked.remove(winner);
            ranked.addFirst(winner);
        }
        boolean anyCell = match.teams.stream().anyMatch(side -> side.cells > 0);
        if (completed && !anyCell) {
            completed = false;
            reason = (reason.isEmpty() ? "" : reason + " ") + "Никто не закрыл ни одной клетки, призов нет.";
        }
        // Teams with no cell get no place; sorting puts them last, so the places stay 1..n without gaps.
        for (int i = 0; i < ranked.size(); i++) ranked.get(i).place = completed && ranked.get(i).cells > 0 ? i + 1 : 0;
        match.winner = completed && winner != null ? winner.preset.key : "";
        match.result = completed ? result(ranked) : new Result(Map.of(), Map.of(), Set.of(), Map.of(), Map.of(), false);
        setPhase(Phase.OVER);
        if (!reason.isEmpty()) {
            chatAll(Component.literal(reason).withStyle(ChatFormatting.YELLOW));
            feed("", reason, "");
        }
        if (winner != null) {
            chatAll(team(winner.preset).append(Component.literal(" победили!").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD)));
            feed(winner.preset.key, "победили!", "");
        }
        if (completed) {
            for (var side : ranked) {
                chatAll(Component.literal(side.place > 0 ? side.place + ". " : "Без места: ").withStyle(ChatFormatting.GRAY)
                    .append(team(side.preset))
                    .append(Component.literal(" · линий " + side.lines + " · клеток " + side.cells).withStyle(ChatFormatting.GRAY)));
            }
        }
        for (var listener : END_LISTENERS) {
            try {
                listener.accept(match.id);
            } catch (RuntimeException failure) {
                LOG.error("A match end listener failed", failure);
            }
        }
    }

    private static Result result(List<Match.Side> ranked) {
        var places = new HashMap<UUID, Integer>();
        var cells = new HashMap<UUID, Integer>();
        var participants = new HashSet<UUID>();
        var names = new HashMap<UUID, String>();
        var colors = new HashMap<UUID, Integer>();
        for (var side : ranked) {
            for (UUID id : side.members) {
                places.put(id, side.place);
                participants.add(id);
                names.put(id, side.names.getOrDefault(id, EngineTeams.name(id)));
                colors.put(id, side.preset.rgb);
            }
        }
        for (var slot : match.cells) for (UUID id : slot.capturers.values()) cells.merge(id, 1, Integer::sum);
        return new Result(Map.copyOf(places), Map.copyOf(cells), Set.copyOf(participants), Map.copyOf(names),
            Map.copyOf(colors), true);
    }

    private static void toLobby() {
        if (search != null) search.release();
        search = null;
        // The roster is read before the phase change: after it nobody is on a roster any more.
        var roster = new ArrayList<UUID>();
        boolean wasRoster = phase == Phase.COUNTDOWN || phase == Phase.LIVE || phase == Phase.OVER;
        if (match != null && wasRoster) for (var side : match.teams) roster.addAll(side.members);
        setPhase(Phase.LOBBY);
        emptySince = -1;
        boolean returned = false;
        for (UUID id : roster) {
            var player = server.getPlayerList().getPlayer(id);
            if (player == null) continue; // stays in pendingReturn: sent to the lobby when he joins again
            sendToLobby(player);
            returned |= config.pendingReturn.remove(id);
        }
        if (returned) config.save();
    }

    /** A roster member back to the lobby: teleport, adventure, inventory/XP/effects wiped (not the ender chest). */
    private static void sendToLobby(ServerPlayer player) {
        var level = lobbyLevel();
        var pos = lobbyPos(level);
        player.teleportTo(level, pos.x(), pos.y(), pos.z(), Set.of(), config.lobbyYaw, 0, false);
        player.resetFallDistance();
        if (player.gameMode() != GameType.CREATIVE) player.setGameMode(GameType.ADVENTURE);
        // Only a member the match start prepared carries match items and the team respawn point.
        if (config.pendingWipe.remove(player.getUUID())) {
            resetBody(player, false);
            player.setRespawnPosition(null, false);
        }
    }

    /** Every second, lobby players only: survival becomes adventure, food stays full; picks of leavers are dropped. */
    private static void lobbyCare() {
        for (ServerPlayer player : lobbyPlayers()) {
            if (player.gameMode() == GameType.SURVIVAL) player.setGameMode(GameType.ADVENTURE);
            if (player.getFoodData().getFoodLevel() < 20) player.getFoodData().setFoodLevel(20);
        }
        if (!ready.isEmpty() && ready.removeIf(id -> {
            var player = server.getPlayerList().getPlayer(id);
            return player == null || !inLobby(player);
        })) changed();
        if (phase != Phase.LOBBY || !EngineTeams.any()) return;
        for (TeamPreset preset : TeamPreset.values()) {
            for (UUID id : EngineTeams.members(preset)) {
                var player = server.getPlayerList().getPlayer(id);
                if (player == null || inLobby(player.level().dimension(), player.position())) continue;
                EngineTeams.remove(server, id);
                chatAll(Component.literal(player.getGameProfile().name() + " ушёл из лобби и выбыл из команды")
                    .withStyle(ChatFormatting.GRAY));
                changed();
            }
        }
    }

    // ---------------------------------------------------------------- players

    private static void joined(ServerPlayer player) {
        if (server == null) return;
        try {
            joined0(player);
        } catch (RuntimeException failure) {
            LOG.error("Bingo Night could not place joining player {}", player.getGameProfile().name(), failure);
        }
        changed();
    }

    /**
     * A roster member of the running match comes back into it (COUNTDOWN: hold() moves him, LIVE: check() prepares him).
     * A player still in pendingReturn without a running match for him is sent to the lobby. Everyone else is left alone.
     */
    private static void joined0(ServerPlayer player) {
        UUID id = player.getUUID();
        if (onRoster(id) || !config.pendingReturn.contains(id)) return;
        sendToLobby(player);
        config.pendingReturn.remove(id);
        config.save();
        player.sendSystemMessage(Component.literal("Матч, в котором ты играл, закончился. Ты в лобби Бинго.")
            .withStyle(ChatFormatting.YELLOW));
    }

    private static void respawned(ServerPlayer player) {
        if (phase != Phase.LIVE || match == null) return;
        var side = match.sideOf(player.getUUID());
        if (side == null || side.start == null) return;
        // Normally the forced respawn point is the team start (or a bed he slept in); a lost one sends him to the
        // world spawn instead, and from there (or the lobby) he goes back to his team start.
        var spawn = Vec3.atBottomCenterOf(server.overworld().getRespawnData().pos());
        boolean atSpawn = player.level() == server.overworld() && player.position().distanceToSqr(spawn) < 64 * 64;
        if (atSpawn || inLobby(player.level().dimension(), player.position())) toStart(player, side);
    }

    /** /bingo: to the lobby spot (only a teleport), unless the player plays in the running match. */
    static String bingo(ServerPlayer player) {
        if (onRoster(player.getUUID())) return "Твой матч идёт, вернуться в лобби можно после его окончания.";
        var level = lobbyLevel();
        var pos = lobbyPos(level);
        player.teleportTo(level, pos.x(), pos.y(), pos.z(), Set.of(), config.lobbyYaw, 0, false);
        player.setDeltaMovement(Vec3.ZERO);
        player.resetFallDistance();
        return null;
    }

    private static void action(ServerPlayer player, EngineWire.Action action) {
        String error = switch (action.kind()) {
            case EngineWire.ACTION_JOIN -> join(player, action.arg());
            case EngineWire.ACTION_LEAVE -> leave(player);
            case EngineWire.ACTION_START -> EngineBridge.canConfigure(player.createCommandSourceStack()) ? startMatch()
                : "Запускать матч может только оператор.";
            case EngineWire.ACTION_LOBBY -> EngineBridge.canConfigure(player.createCommandSourceStack()) ? backToLobby()
                : "Вернуть всех в лобби может только оператор.";
            case EngineWire.ACTION_READY -> ready(player, "1".equals(action.arg()));
            default -> null;
        };
        if (error != null) player.sendSystemMessage(Component.literal(error).withStyle(ChatFormatting.RED));
    }

    /** Lobby ready mark from the HUD. Returns a Russian error, or null. */
    private static String ready(ServerPlayer player, boolean on) {
        if (phase != Phase.LOBBY) return "Отметиться готовым можно только в лобби, пока матч не начался.";
        if (!inLobby(player)) return "Сначала зайди в лобби Бинго: " + BingoCommands.root();
        boolean changedNow = on ? ready.add(player.getUUID()) : ready.remove(player.getUUID());
        if (changedNow) changed();
        return null;
    }

    // ---------------------------------------------------------------- helpers

    private static ServerLevel lobbyLevel() {
        if (!config.lobbyDimension.isEmpty()) {
            var key = Identifier.tryParse(config.lobbyDimension);
            var level = key == null ? null : server.getLevel(ResourceKey.create(Registries.DIMENSION, key));
            if (level != null) return level;
        }
        return server.overworld();
    }

    /** The saved lobby spot, or the overworld spawn when none is saved (or its dimension is gone). */
    private static Vec3 lobbyPos(ServerLevel level) {
        boolean saved = level.dimension().identifier().toString().equals(config.lobbyDimension);
        return saved ? new Vec3(config.lobbyX, config.lobbyY, config.lobbyZ)
            : Vec3.atBottomCenterOf(server.overworld().getRespawnData().pos());
    }

    private static void toStart(ServerPlayer player, Match.Side side) {
        var start = Vec3.atBottomCenterOf(side.start);
        player.teleportTo(server.overworld(), start.x(), start.y(), start.z(), Set.of(), yawTo(side.start, match.centre), 0, false);
        player.setDeltaMovement(Vec3.ZERO);
        player.resetFallDistance();
    }

    private static float yawTo(BlockPos from, BlockPos to) {
        return (float) Math.toDegrees(Math.atan2(-(to.getX() - from.getX()), to.getZ() - from.getZ()));
    }

    private static BlockPos spiralPoint(int n) {
        int x = 0, z = 0, dx = 1, dz = 0, leg = 1, step = 0, turns = 0;
        for (int i = 0; i < n; i++) {
            x += dx;
            z += dz;
            if (++step == leg) {
                step = 0;
                int t = dx;
                dx = -dz;
                dz = t;
                if (++turns % 2 == 0) leg++;
            }
        }
        var spawn = server.overworld().getRespawnData().pos();
        return new BlockPos(spawn.getX() + x * config.areaStep, 64, spawn.getZ() + z * config.areaStep);
    }

    /** Centre of match area n, or null when the area does not fit inside the world border. */
    private static BlockPos area(int n) {
        var centre = spiralPoint(n);
        var border = server.overworld().getWorldBorder();
        double margin = config.spawnDistance + 96;
        return border.getDistanceToBorder(centre.getX(), centre.getZ()) >= margin ? centre : null;
    }

    private static void morning() {
        try {
            var clock = server.registryAccess().lookupOrThrow(Registries.WORLD_CLOCK).getOrThrow(WorldClocks.OVERWORLD);
            server.clockManager().moveToTimeMarker(clock, ClockTimeMarkers.DAY);
        } catch (RuntimeException failure) {
            LOG.warn("Could not set the morning for the match", failure);
        }
    }

    private static Match.Slot resolve(Match.Slot slot) {
        var def = slot.def;
        switch (def.kind()) {
            case ITEM -> slot.item = item(def.item());
            case ANY_OF -> slot.items = def.items().stream().map(Engine::item).filter(java.util.Objects::nonNull).toList();
            case STAT -> slot.stat = stat(def.statType(), def.statName());
            case ADVANCEMENT -> {
                var key = Identifier.tryParse(def.advancement());
                slot.advancement = key == null ? null : server.getAdvancements().get(key);
            }
            default -> {}
        }
        return slot;
    }

    private static Item item(String id) {
        var key = Identifier.tryParse(id);
        return key == null || !BuiltInRegistries.ITEM.containsKey(key) ? null : BuiltInRegistries.ITEM.getValue(key);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Stat<?> stat(String type, String name) {
        var typeKey = Identifier.tryParse(type);
        var nameKey = Identifier.tryParse(name);
        if (typeKey == null || nameKey == null || !BuiltInRegistries.STAT_TYPE.containsKey(typeKey)) return null;
        StatType statType = BuiltInRegistries.STAT_TYPE.getValue(typeKey);
        if (statType == null || !statType.getRegistry().containsKey(nameKey)) return null;
        Object value = statType.getRegistry().getValue(nameKey);
        return value == null ? null : statType.get(value);
    }

    private static CellPool.Def def(String id) {
        if (match != null) for (var slot : match.cells) if (slot.def.id().equals(id)) return slot.def;
        return pool == null ? null : pool.get(id);
    }

    private static int amount(CellPool.Def def) {
        return def.kind() == CellPool.Kind.ITEM || def.kind() == CellPool.Kind.ANY_OF ? def.count()
            : def.kind() == CellPool.Kind.ADVANCEMENT ? 1 : def.min();
    }

    private static Component name(CellPool.Def def) {
        if (!def.name().isBlank()) return Component.literal(def.name());
        String id = switch (def.kind()) {
            case ITEM -> def.item();
            case ANY_OF -> def.items().getFirst();
            default -> "";
        };
        var item = id.isEmpty() ? null : item(id);
        if (item == null) return Component.literal(def.id());
        MutableComponent text = Component.empty();
        if (def.count() > 1) text.append(def.count() + " × ");
        text.append(new ItemStack(item).getHoverName());
        if (def.kind() == CellPool.Kind.ANY_OF && def.items().size() > 1) text.append(" (или похожее)");
        return text;
    }

    private static MutableComponent team(TeamPreset preset) {
        return Component.literal(preset.title).withColor(preset.rgb);
    }

    private static int elapsed() {
        if (match == null) return 0;
        if (phase == Phase.OVER || match.endSecond >= 0) return Math.max(0, match.endSecond);
        return match.liveTick < 0 ? 0 : (int) ((now - match.liveTick) / 20);
    }

    private static void feed(String team, String text, String item) {
        if (match == null) return;
        match.feed.add(new EngineWire.Feed(elapsed(), team, text, item));
        if (match.feed.size() > FEED_KEEP) match.feed.removeFirst();
        changed();
    }

    /** Engine chat goes to the audience only (roster plus lobby players), never server-wide. */
    private static void chatAll(Component message) {
        for (ServerPlayer player : audience()) player.sendSystemMessage(message);
    }

    private static void overlayAll(Component message) {
        if (match == null) return;
        for (var side : match.teams) {
            for (UUID id : side.members) {
                var player = server.getPlayerList().getPlayer(id);
                if (player != null) player.sendOverlayMessage(message);
            }
        }
    }

    // ---------------------------------------------------------------- view and broadcast

    private static MatchView buildView() {
        if (server == null) return MatchView.EMPTY;
        boolean inMatch = match != null && phase != Phase.LOBBY;
        var teams = new ArrayList<MatchView.TeamView>();
        if (inMatch) {
            for (var side : match.teams) {
                teams.add(new MatchView.TeamView(side.preset.key, side.preset.title, side.preset.rgb, List.copyOf(side.members),
                    side.members.stream().map(id -> side.names.getOrDefault(id, EngineTeams.name(id))).toList(),
                    side.cells, side.lines, side.place));
            }
        } else {
            var online = lobbyPlayers().stream().map(ServerPlayer::getUUID).collect(java.util.stream.Collectors.toSet());
            for (TeamPreset preset : TeamPreset.values()) {
                var members = EngineTeams.members(preset).stream().filter(online::contains).toList();
                teams.add(new MatchView.TeamView(preset.key, preset.title, preset.rgb, List.copyOf(members),
                    members.stream().map(EngineTeams::name).toList(), 0, 0, 0));
            }
        }
        var cells = new ArrayList<MatchView.CellView>();
        if (inMatch) {
            for (var slot : match.cells) {
                var def = slot.def;
                cells.add(new MatchView.CellView(slot.index, def.id(), def.kind(), def.iconId(), def.items(), amount(def),
                    def.name(), def.lore(), List.copyOf(slot.captured), slot.lockedBy, Map.copyOf(slot.capturers)));
            }
        }
        int elapsed = inMatch ? elapsed() : 0;
        int remaining = !inMatch || match.timeLimitSec <= 0 ? -1 : Math.max(0, match.timeLimitSec - elapsed);
        long inPhase = now - phaseTick;
        int left = switch (phase) {
            case COUNTDOWN -> (int) Math.max(0, (config.countdownSec * 20L - inPhase + 19) / 20);
            case OVER -> (int) Math.max(0, (config.overSec * 20L - inPhase + 19) / 20);
            default -> 0;
        };
        return new MatchView(phase, match == null ? "" : match.id, match == null ? 0 : match.seed, elapsed, remaining, left,
            goalText(), inMatch ? match.lockout : config.lockout, List.copyOf(teams), List.copyOf(cells),
            match == null || !inMatch ? "" : match.winner);
    }

    private static void broadcast() {
        if (server == null || !dirty && now - lastBroadcast < (phase == Phase.LOBBY ? 100 : 20)) return;
        var current = view();
        if (dirty) for (var listener : LISTENERS) listener.changed(server, current);
        dirty = false;
        lastBroadcast = now;
        var shared = shared(current);
        var lobby = lobby();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) send(player, current, shared, lobby);
    }

    static boolean hidden(MatchView.CellView cell) {
        return match != null && "hidden".equals(match.mode) && phase != Phase.OVER && cell.captured().isEmpty();
    }

    private record Shared(List<EngineWire.Team> teams, List<EngineWire.Cell> cells, List<EngineWire.Feed> feed,
                          List<EngineWire.Place> places) {}

    private static List<EngineWire.Cell> lobbyCard() {
        var chosen = draft(false);
        if (chosen == null) return List.of();
        var out = new ArrayList<EngineWire.Cell>();
        for (var def : chosen.cells()) {
            if ("hidden".equals(config.mode())) {
                out.add(new EngineWire.Cell("night_hidden_" + out.size(), EngineWire.KIND_TASK, "minecraft:paper",
                    List.of(), 1, "Скрытая клетка", "Откроется после находки", List.of(), ""));
            } else {
                out.add(new EngineWire.Cell(def.id(), def.kind().wire, def.iconId(),
                    def.kind() == CellPool.Kind.ANY_OF ? def.items() : List.of(), amount(def), def.name(), def.lore(), List.of(), ""));
            }
        }
        return List.copyOf(out);
    }

    private static Shared shared(MatchView current) {
        var teams = current.teams().stream().map(team -> {
            var members = new ArrayList<EngineWire.Member>();
            for (int i = 0; i < team.members().size(); i++) {
                members.add(new EngineWire.Member(team.members().get(i), team.memberNames().get(i)));
            }
            return new EngineWire.Team(team.key(), team.name(), team.rgb(), List.copyOf(members));
        }).toList();
        var cells = current.phase() == Phase.LOBBY ? lobbyCard() : current.cells().stream().map(cell -> hidden(cell)
            ? new EngineWire.Cell("night_hidden_" + cell.index(), EngineWire.KIND_TASK, "minecraft:paper", List.of(), 1,
                "Скрытая клетка", "Откроется после находки", List.of(), "")
            : new EngineWire.Cell(cell.id(), cell.kind().wire, cell.itemId(),
            cell.kind() == CellPool.Kind.ANY_OF ? cell.items() : List.of(), cell.count(), cell.name(), cell.lore(),
            cell.captured(), cell.lockedBy())).toList();
        List<EngineWire.Feed> feed = match == null || current.phase() == Phase.LOBBY ? List.of()
            : List.copyOf(match.feed.subList(Math.max(0, match.feed.size() - EngineWire.MAX_FEED), match.feed.size()));
        List<EngineWire.Place> places = current.phase() != Phase.OVER ? List.of() : current.teams().stream()
            .filter(team -> team.place() > 0).sorted(Comparator.comparingInt(MatchView.TeamView::place))
            .map(team -> new EngineWire.Place(team.key(), team.place(), team.lines(), team.cells())).toList();
        return new Shared(teams, cells, feed, places);
    }

    /** Lobby extras for new clients: the host (first operator in the lobby, else the first online operator), ready marks, options. */
    private static EngineWire.Lobby lobby() {
        String host = "";
        String fallback = "";
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (!EngineBridge.canConfigure(player.createCommandSourceStack())) continue;
            String name = player.getGameProfile().name();
            if (inLobby(player)) {
                host = name;
                break;
            }
            if (fallback.isEmpty()) fallback = name;
        }
        if (host.isEmpty()) host = fallback;
        var options = new LinkedHashMap<String, String>();
        for (String option : LOBBY_OPTIONS) options.put(option, config.get(option));
        options.put("matchModes", Integer.toString(config.modeTemplates.size()));
        for (int i = 0; i < config.modeTemplates.size(); i++) {
            var template = config.modeTemplates.get(i);
            options.put("mode" + i, template.id() + "|" + template.title());
        }
        String workshop = EngineBridge.workshopEventTemplate();
        String selectedEvents = config.eventTemplate.isEmpty() ? workshop : config.eventTemplate;
        options.put("questMode", effectiveQuestMode());
        options.put("modeEvents", EngineBridge.eventTemplateTitle(selectedEvents));
        for (var template : config.modeTemplates) {
            if (template.events().equals(selectedEvents) && template.options().entrySet().stream()
                .allMatch(entry -> entry.getValue().equals("questMode".equals(entry.getKey()) ? effectiveQuestMode() : config.get(entry.getKey())))) {
                options.put("activeMode", template.title());
                break;
            }
        }
        options.put("workshopEvents", EngineBridge.eventTemplateTitle(workshop));
        if (phase == Phase.LIVE && match != null) options.put("paused", Boolean.toString(match.paused));
        return new EngineWire.Lobby(host, List.copyOf(ready), Collections.unmodifiableMap(options));
    }

    private static void send(ServerPlayer player, MatchView current, Shared shared, EngineWire.Lobby lobby) {
        if (!hasClientMod(player)) return;
        // Lobby/STARTING: the picked (drafted) team; COUNTDOWN..OVER the view holds only the roster. Anyone else gets "".
        var mine = current.teamOf(player.getUUID());
        boolean canStart = EngineBridge.canConfigure(player.createCommandSourceStack())
            && (inLobby(player) || onRoster(player.getUUID()));
        ServerPlayNetworking.send(player, new EngineWire.State(current.phase().ordinal(), current.matchId(), current.elapsedSec(),
            current.remainingSec(), current.phaseSecondsLeft(), current.goal(), current.lockout(), mine == null ? "" : mine.key(),
            shared.teams(), shared.cells(), shared.feed(), shared.places(), canStart));
        if (lobby != null && ServerPlayNetworking.canSend(player, EngineWire.Lobby.TYPE)) {
            // Each client gets only its own balance. Never mutate the shared lobby options.
            int coins = EngineBridge.coins(player);
            if (coins >= 0) {
                var options = new LinkedHashMap<>(lobby.options());
                options.put("wallet", Integer.toString(coins));
                lobby = new EngineWire.Lobby(lobby.host(), lobby.ready(), options);
            }
            ServerPlayNetworking.send(player, lobby);
        }
    }

    // ---------------------------------------------------------------- command handlers (EngineCommands)

    static int setOption(CommandSourceStack source, String typed, String value) {
        String option = EngineConfig.canonical(typed);
        if (option == null) return unknownOption(source, typed);
        String oldMode = config.mode(), previous = config.get(option), oldMix = config.cardMix;
        String error = config.set(option, value);
        boolean affectsCard = Set.of("difficulty", "cardMix", "maxTasks", "kit").contains(option);
        Draft checked = null;
        if (error == null && affectsCard && !"auto".equals(config.cardMix)) {
            checked = makeDraft();
            if (checked == null) error = "Не хватает подходящих клеток. Измени ранги, фильтр, лимит заданий или стартовый набор";
        }
        if (error == null && !config.save()) error = "Не удалось сохранить engine.json";
        if (error != null) {
            config.set(option, previous);
            config.set("playMode", oldMode);
            config.cardMix = oldMix;
            source.sendFailure(Component.literal(EngineConfig.label(option) + ": " + error + ". ")
                .append(BingoCommands.link("Подробнее", BingoCommands.root() + " set " + option, ChatFormatting.GRAY,
                    "Можно: " + EngineConfig.allowed(option))));
            return 0;
        }
        if (affectsCard && (!previous.equals(config.get(option)) || !oldMix.equals(config.cardMix))) {
            draft = checked;
            if (phase == Phase.LOBBY) ready.clear();
        }
        changed();
        String applies = phase == Phase.LOBBY || EngineConfig.LIVE.contains(option) ? "" : " (со следующего матча)";
        return BingoCommands.ok(source, EngineConfig.label(option) + ": " + config.display(option) + applies);
    }

    static int modePreset(CommandSourceStack source, String action, String argument) {
        if ("events".equals(action)) {
            String previous = config.eventTemplate;
            config.eventTemplate = EngineBridge.workshopEventTemplate();
            if (!config.save()) {
                config.eventTemplate = previous;
                return BingoCommands.reply(source, "Не удалось привязать ивенты", null);
            }
            changed();
            return BingoCommands.reply(source, null, "Используется выбранный шаблон ивентов из мастерской.");
        }
        String id = argument.strip();
        if ("save".equals(action)) {
            if (!ModeTemplate.validTitle(id)) return BingoCommands.reply(source, "Введи название до 32 символов", null);
            if (config.modeTemplates.stream().anyMatch(template -> template.title().equalsIgnoreCase(id)))
                return BingoCommands.reply(source, "Такое название уже есть. Выбери шаблон и нажми «Обновить»", null);
            if (config.modeTemplates.size() >= MatchModes.LIMIT)
                return BingoCommands.reply(source, "Можно сохранить до " + MatchModes.LIMIT + " режимов", null);
            var templates = new ArrayList<>(config.modeTemplates);
            templates.add(captureMode(UUID.randomUUID().toString(), id));
            return saveModes(source, templates, "Режим «" + id + "» сохранён.");
        }
        var template = config.modeTemplates.stream().filter(mode -> mode.id().equals(id)).findFirst().orElse(null);
        if (template == null) return BingoCommands.reply(source, "Шаблон не найден", null);
        if ("load".equals(action)) return loadMode(source, template);
        var templates = new ArrayList<>(config.modeTemplates);
        if ("update".equals(action)) {
            templates.set(templates.indexOf(template), captureMode(template.id(), template.title()));
            return saveModes(source, templates, "Режим «" + template.title() + "» обновлён.");
        }
        if ("delete".equals(action)) {
            templates.remove(template);
            return saveModes(source, templates, "Режим «" + template.title() + "» удалён.");
        }
        return BingoCommands.reply(source, "Неизвестное действие с режимом", null);
    }

    private static ModeTemplate captureMode(String id, String title) {
        String linked = config.eventTemplate.isEmpty() ? EngineBridge.workshopEventTemplate() : config.eventTemplate;
        var template = ModeTemplate.capture(id, title, config, linked);
        var options = new LinkedHashMap<>(template.options());
        options.put("questMode", effectiveQuestMode());
        return new ModeTemplate(id, title, Map.copyOf(options), linked);
    }

    private static String effectiveQuestMode() {
        return "auto".equals(config.questMode) ? EngineBridge.defaultQuestMode() : config.questMode;
    }

    private static int saveModes(CommandSourceStack source, List<ModeTemplate> templates, String message) {
        var before = config.modeTemplates;
        config.modeTemplates = List.copyOf(templates);
        if (!config.save()) {
            config.modeTemplates = before;
            return BingoCommands.reply(source, "Не удалось сохранить режимы", null);
        }
        changed();
        return BingoCommands.reply(source, null, message);
    }

    private static int loadMode(CommandSourceStack source, ModeTemplate template) {
        if (!template.events().isEmpty() && EngineBridge.eventTemplateTitle(template.events()).isEmpty())
            return BingoCommands.reply(source, "Связанный шаблон ивентов отсутствует", null);
        var before = ModeTemplate.capture("", "", config, config.eventTemplate);
        String error = template.apply(config);
        Draft checked = error == null ? makeDraft() : null;
        if (error == null && checked == null) error = "Не хватает подходящих клеток для этого режима";
        if (error == null && !config.save()) error = "Не удалось сохранить настройки режима";
        if (error != null) {
            before.apply(config);
            return BingoCommands.reply(source, error, null);
        }
        draft = checked;
        if (phase == Phase.LOBBY) ready.clear();
        changed();
        return BingoCommands.reply(source, null, "Режим «" + template.title() + "» выбран.");
    }

    /** One option: what it means, its value now and the allowed values with clickable examples. */
    static int option(CommandSourceStack source, String typed) {
        String option = EngineConfig.canonical(typed);
        if (option == null) return unknownOption(source, typed);
        String root = BingoCommands.root();
        BingoCommands.info(source, Component.literal(option).withStyle(ChatFormatting.GOLD)
            .append(Component.literal(" = " + config.display(option)).withStyle(ChatFormatting.WHITE)));
        BingoCommands.info(source, Component.literal("  " + EngineConfig.label(option)).withStyle(ChatFormatting.GRAY));
        var values = Component.literal("  Можно: " + EngineConfig.allowed(option) + ". Например: ").withStyle(ChatFormatting.GRAY);
        var examples = EngineConfig.suggestions(option);
        for (int i = 0; i < examples.size(); i++) {
            if (i > 0) values.append(Component.literal(" · ").withStyle(ChatFormatting.DARK_GRAY));
            String command = root + " set " + option + " " + examples.get(i);
            values.append(BingoCommands.link(examples.get(i), command, ChatFormatting.YELLOW, command));
        }
        return BingoCommands.info(source, values);
    }

    /** /bingo set alone: every option with its value and meaning, each line clickable. */
    static int options(CommandSourceStack source) {
        String root = BingoCommands.root();
        BingoCommands.info(source, BingoCommands.heading("Настройки матча"));
        for (String option : EngineConfig.OPTIONS) {
            var hover = EngineConfig.label(option) + "\nМожно: " + EngineConfig.allowed(option)
                + "\nНажми, чтобы изменить";
            BingoCommands.info(source, Component.literal(" ")
                .append(BingoCommands.link(option, root + " set " + option + " ", ChatFormatting.YELLOW, hover))
                .append(Component.literal(" = " + config.display(option)).withStyle(ChatFormatting.WHITE))
                .append(Component.literal(" - " + EngineConfig.label(option)).withStyle(ChatFormatting.GRAY)));
        }
        BingoCommands.info(source, Component.literal("Изменить: " + root + " set <настройка> <значение>"
            + (phase == Phase.LOBBY ? "" : " · overSec и lobbyRadius сразу, остальное со следующего матча"))
            .withStyle(ChatFormatting.DARK_GRAY));
        return 1;
    }

    private static int unknownOption(CommandSourceStack source, String typed) {
        source.sendFailure(Component.literal("Нет настройки «" + typed + "». Все настройки: ")
            .append(BingoCommands.link(BingoCommands.root() + " set", BingoCommands.root() + " set", ChatFormatting.YELLOW,
                "Таблица настроек матча")));
        return 0;
    }

    static int setLobby(CommandSourceStack source, ServerPlayer player) {
        config.lobbyDimension = player.level().dimension().identifier().toString();
        config.lobbyX = player.getX();
        config.lobbyY = player.getY();
        config.lobbyZ = player.getZ();
        config.lobbyYaw = player.getYRot();
        if (!config.save()) return BingoCommands.fail(source, "Не удалось сохранить engine.json.");
        changed();
        return BingoCommands.ok(source, "Лобби теперь здесь: " + config.lobbyDimension + " " + (int) Math.floor(config.lobbyX)
            + " " + (int) Math.floor(config.lobbyY) + " " + (int) Math.floor(config.lobbyZ) + ".");
    }

    static int status(CommandSourceStack source) {
        var current = view();
        boolean inMatch = current.phase() != Phase.LOBBY && match != null;
        BingoCommands.info(source, BingoCommands.heading("Бинго · " + current.phase().label
            + (inMatch ? " · матч №" + match.number : "")));
        statusLine(source, "Цель", current.goal() + (current.lockout() ? " · локаут" : ""));
        if (current.phase() == Phase.LIVE) {
            statusLine(source, "Время", current.elapsedSec() / 60 + " мин" + (current.remainingSec() >= 0
                ? " · осталось " + (current.remainingSec() + 59) / 60 + " мин" : ""));
        }
        boolean anyone = false;
        for (var team : current.teams()) {
            if (team.members().isEmpty()) continue;
            anyone = true;
            BingoCommands.info(source, Component.literal(" " + team.name()).withColor(team.rgb())
                .append(Component.literal(": " + String.join(", ", team.memberNames())).withStyle(ChatFormatting.WHITE))
                .append(Component.literal(current.phase() == Phase.LOBBY ? ""
                    : " · клеток " + team.cells() + " · линий " + team.lines()).withStyle(ChatFormatting.GRAY)));
        }
        if (!anyone) statusLine(source, "Команды", current.phase() == Phase.LOBBY ? "пока никто не выбрал" : "нет");
        statusLine(source, "Клеток в пуле", String.valueOf(pool == null ? 0 : pool.size()));
        if (EngineBridge.canConfigure(source)) {
            String root = BingoCommands.root();
            BingoCommands.info(source, Component.literal(" Настройки матча: ").withStyle(ChatFormatting.GRAY)
                .append(BingoCommands.link(root + " set", root + " set", ChatFormatting.YELLOW, "Таблица настроек матча")));
        }
        return 1;
    }

    private static void statusLine(CommandSourceStack source, String title, String value) {
        BingoCommands.info(source, Component.literal(" " + title + ": ").withStyle(ChatFormatting.GRAY)
            .append(Component.literal(value).withStyle(ChatFormatting.WHITE)));
    }
}
