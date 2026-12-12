package dev.minihub.quests;

import java.io.Closeable;
import java.lang.reflect.Method;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import net.fabricmc.loader.api.FabricLoader;

/** Uses Bingo's public API without making Bingo a required dependency. */
final class BingoRoundSource implements RoundSource {
    static final String MOD_ID = "yet-another-minecraft-bingo";

    private final Method instance;
    private final Method cards;
    private final Method game;
    private final Method teams;
    private final Method teamId;
    private final Method teamPlayers;
    private final Method[] teamColor;
    private Map<UUID, Team> teamByPlayer = Map.of();
    private boolean warnedAboutRankings;
    private final Method activeCard;
    private final Method cardId;
    private final Method cardSeed;
    private final Method gameId;
    private final Method gameState;
    private final Method timeRemaining;
    private final Object playingState;
    private final Object countdownState;
    private final Object postgameState;
    private final Object nextRoundState;

    private BingoRoundSource() throws ReflectiveOperationException {
        Class<?> api = Class.forName("me.jfenn.bingo.api.BingoApi");
        instance = api.getMethod("getINSTANCE");
        cards = instance.getReturnType().getMethod("getCards");
        game = instance.getReturnType().getMethod("getGame");
        teams = instance.getReturnType().getMethod("getTeams");
        Class<?> team = Class.forName("me.jfenn.bingo.api.data.IBingoTeam");
        teamId = team.getMethod("getId");
        teamPlayers = team.getMethod("getPlayers");
        teamColor = findTeamColor();
        activeCard = cards.getReturnType().getMethod("getActiveCard");
        cardId = activeCard.getReturnType().getMethod("getId");
        cardSeed = activeCard.getReturnType().getMethod("getSeed");
        gameId = game.getReturnType().getMethod("getId");
        gameState = game.getReturnType().getMethod("getState");
        timeRemaining = findTimer(game.getReturnType());
        playingState = gameState.getReturnType().getField("PLAYING").get(null);
        countdownState = gameState.getReturnType().getField("COUNTDOWN").get(null);
        postgameState = gameState.getReturnType().getField("POSTGAME").get(null);
        nextRoundState = gameState.getReturnType().getField("STARTING_NEXT_ROUND").get(null);
    }

    private static Method[] findTeamColor() {
        try {
            var unwrap = Class.forName("me.jfenn.bingo.api.BingoTeamImpl").getMethod("getTeam");
            var formatting = unwrap.getReturnType().getMethod("getTextColor");
            return new Method[]{unwrap, formatting, formatting.getReturnType().getMethod("getColorValue")};
        } catch (ReflectiveOperationException | LinkageError unsupported) {
            return null;
        }
    }

    private Integer color(Object team) {
        if (teamColor == null || !teamColor[0].getDeclaringClass().isInstance(team)) return null;
        try {
            var formatting = teamColor[1].invoke(teamColor[0].invoke(team));
            return formatting == null ? null : (Integer) teamColor[2].invoke(formatting);
        } catch (ReflectiveOperationException ignored) {
            return null;
        }
    }

    private static Method findTimer(Class<?> gameApi) {
        try {
            return gameApi.getMethod("getTimeRemaining");
        } catch (NoSuchMethodException unsupported) {
            return null;
        }
    }

    @Override
    public Duration timeRemaining() throws ReflectiveOperationException {
        if (timeRemaining == null) throw new NoSuchMethodException("Bingo game timer");
        Object api = instance.invoke(null);
        Object currentGame = api == null ? null : game.invoke(api);
        if (currentGame == null || !playingState.equals(gameState.invoke(currentGame))) return Duration.ZERO;
        // Bingo returns null for matches with no time limit.
        return (Duration) timeRemaining.invoke(currentGame);
    }

    static BingoRoundSource connect() {
        if (!FabricLoader.getInstance().isModLoaded(MOD_ID)) return null;
        try {
            return new BingoRoundSource();
        } catch (ReflectiveOperationException | LinkageError error) {
            QuestsMod.LOG.error("The installed Bingo version does not expose the card API", error);
            return null;
        }
    }

    @Override
    public Closeable onGameEnded(Consumer<String> complete) throws ReflectiveOperationException {
        Class<?> eventType = Class.forName("me.jfenn.bingo.api.event.GameEndedEvent");
        Method endedId = eventType.getMethod("getId");
        Object listener = Class.forName("me.jfenn.bingo.api.BingoEvents").getField("GAME_ENDED").get(null);
        Consumer<Object> callback = event -> {
            try {
                complete.accept(String.valueOf(endedId.invoke(event)));
            } catch (ReflectiveOperationException error) {
                QuestsMod.LOG.warn("Could not read the finished Bingo game ID", error);
            }
        };
        return (Closeable) listener.getClass().getMethod("register", Consumer.class).invoke(listener, callback);
    }

    @Override
    public Team team(UUID player) {
        return teamByPlayer.get(player);
    }

    @SuppressWarnings("unchecked")
    private List<UUID> members(Object team) throws ReflectiveOperationException {
        return List.copyOf((List<UUID>) teamPlayers.invoke(team));
    }

    private void updateTeams(Object api) throws ReflectiveOperationException {
        var current = new HashMap<UUID, Team>();
        for (Object entry : (Iterable<?>) teams.invoke(api)) {
            var team = new Team((String) teamId.invoke(entry), members(entry), color(entry));
            for (UUID player : team.members()) current.put(player, team);
        }
        teamByPlayer = current;
    }

    // Bingo 2.15.1 exposes the final rankings in its postgame snapshot.
    @Override
    public FinalResult finalResult(String expectedGame) {
        try {
            Object api = instance.invoke(null);
            Object current = api == null ? null : game.invoke(api);
            if (current == null || !postgameState.equals(gameState.invoke(current))
                    || !expectedGame.equals(String.valueOf(gameId.invoke(current)))) return null;
            var stateField = api.getClass().getDeclaredField("state");
            stateField.setAccessible(true);
            Object state = stateField.get(api);
            Object result = state.getClass().getMethod("getGameOverInfo$me_jfenn_common_bingo_common").invoke(state);
            if (result == null) return null;

            Object reason = call(result, "getReason");
            boolean timedOut = reason.getClass().getName().equals("me.jfenn.bingo.common.game.GameEndReason$Timer");
            Class<?> reasonType = Class.forName("me.jfenn.bingo.common.game.GameEndReason");
            if (!timedOut && (boolean) reasonType.getMethod("isForfeit").invoke(reason)) {
                return new FinalResult(Map.of(), Map.of(), Set.of(), Map.of(), false);
            }
            var ranking = timedOut ? timedRankings(state)
                : (List<?>) call(result, "getScoreRankings");
            Map<String, Integer> teamPlace = new HashMap<>();
            for (Object entry : ranking) {
                Class<?> type = entry.getClass();
                int place = (int) type.getMethod("getIndex").invoke(entry) + 1;
                if (place <= 3) teamPlace.put((String) type.getMethod("getKey-zo6Dpdc").invoke(entry), place);
            }
            Map<UUID, Integer> placements = new HashMap<>();
            Class<?> teamImpl = Class.forName("me.jfenn.bingo.api.BingoTeamImpl");
            Method internalTeam = teamImpl.getMethod("getTeam");
            Method internalKey = internalTeam.getReturnType().getMethod("getKey-zo6Dpdc");
            Method internalPlayers = internalTeam.getReturnType().getMethod("getPlayers");
            var labels = new HashMap<UUID, PlayerLabel>();
            for (Object entry : (Iterable<?>) teams.invoke(api)) {
                var team = internalTeam.invoke(entry);
                Integer place = teamPlace.get(internalKey.invoke(team));
                if (place != null) for (UUID member : members(entry)) placements.merge(member, place, Math::min);
                Integer rgb = color(entry);
                for (Object member : (Iterable<?>) internalPlayers.invoke(team)) {
                    var type = member.getClass();
                    var uuid = (UUID) type.getMethod("getUuid").invoke(member);
                    var name = (String) type.getMethod("getName").invoke(member);
                    labels.put(uuid, new PlayerLabel(name, rgb));
                }
            }
            Map<?, ?> playerInfo = (Map<?, ?>) call(result, "getPlayerInfo");
            Map<UUID, Integer> captured = new HashMap<>();
            var participants = new HashSet<UUID>();
            for (var entry : playerInfo.entrySet()) {
                var player = (UUID) entry.getKey();
                participants.add(player);
                var info = entry.getValue();
                int count = (int) call(info, "getCapturedItems");
                if (count > 0) captured.put(player, count);
            }
            return new FinalResult(Map.copyOf(placements), Map.copyOf(captured), Set.copyOf(participants), Map.copyOf(labels), true);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            if (!warnedAboutRankings) QuestsMod.LOG.warn("Could not read final Bingo placements", failure);
            warnedAboutRankings = true;
            return null;
        }
    }

    private static List<?> timedRankings(Object state) throws ReflectiveOperationException {
        // The postgame presentation can collapse placements in Infinite mode.
        Class<?> service = Class.forName("me.jfenn.bingo.common.scoring.ScoreRankingService");
        return (List<?>) service.getMethod("getScoreRankings", state.getClass()).invoke(service.getField("INSTANCE").get(null), state);
    }

    private boolean warnedAboutCaptures;

    /** Current cell count of every Bingo team (team id -> items), empty when Bingo is not reachable. */
    @Override
    public Map<String, Integer> teamCells() {
        try {
            Object api = instance.invoke(null);
            if (api == null) return Map.of();
            var result = new HashMap<String, Integer>();
            for (Object entry : (Iterable<?>) teams.invoke(api)) {
                Object score = call(entry, "getScore");
                int items = score == null ? 0 : (int) call(score, "getItems");
                result.put((String) teamId.invoke(entry), items);
            }
            return result;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            return Map.of();
        }
    }

    /** Captured objectives of the active card. Uses Bingo internals (BingoObjective.getPlayers) when available. */
    @Override
    public List<Capture> captures() {
        try {
            Object api = instance.invoke(null);
            Object card = api == null ? null : activeCard.invoke(cards.invoke(api));
            if (card == null) return List.of();
            var result = new java.util.ArrayList<Capture>();
            Map<?, ?> objectives = (Map<?, ?>) call(card, "getObjectives");
            var grid = gridIds(card, objectives);
            for (var entry : objectives.entrySet()) {
                Object objective = entry.getValue();
                String id = String.valueOf(entry.getKey());
                if (!grid.contains(id)) continue;
                String item = itemId(objective);
                Map<?, ?> players = (Map<?, ?>) call(objective, "getPlayers");
                for (Object player : players.keySet()) result.add(new Capture(id, item, (UUID) player));
            }
            return result;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            if (!warnedAboutCaptures) QuestsMod.LOG.warn("Could not read captured Bingo cells", failure);
            warnedAboutCaptures = true;
            return List.of();
        }
    }

    /** All objectives of the active card in card order, captured or not. Empty when Bingo is not reachable. */
    @Override
    public List<CardCell> cardCells() {
        try {
            Object api = instance.invoke(null);
            Object card = api == null ? null : activeCard.invoke(cards.invoke(api));
            if (card == null) return List.of();
            var result = new java.util.ArrayList<CardCell>();
            Map<?, ?> objectives = (Map<?, ?>) call(card, "getObjectives");
            for (String id : gridIds(card, objectives)) {
                Object objective = objectives.get(id);
                if (objective != null) result.add(new CardCell(id, itemId(objective)));
            }
            return result;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            return List.of();
        }
    }

    /**
     * Objective ids of the visible card grid in card order (getEntries). The objective map also holds objectives that
     * are not on the grid, so it is only the fallback when the entries cannot be read.
     */
    private static java.util.LinkedHashSet<String> gridIds(Object card, Map<?, ?> objectives) {
        var ids = new java.util.LinkedHashSet<String>();
        try {
            for (Object entry : (List<?>) call(card, "getEntries")) {
                Object id = call(entry, "getObjectiveId");
                if (id != null) ids.add(String.valueOf(id));
            }
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // Older Bingo: no entry list.
        }
        if (ids.isEmpty()) for (Object key : objectives.keySet()) ids.add(String.valueOf(key));
        return ids;
    }

    private static String itemId(Object objective) {
        // Cached per class: objectives without getItemId (advancement, inverse...) cost no exception.
        Method getter = method(objective.getClass(), "getItemId");
        if (getter == null) return "";
        try {
            Object value = getter.invoke(objective);
            if (value != null) return String.valueOf(value);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // Broken objective: treat as a non-item cell.
        }
        return "";
    }

    /** Public no-argument methods by class and name, looked up once (empty = the class has none). */
    private static final Map<Class<?>, Map<String, java.util.Optional<Method>>> METHODS = new java.util.concurrent.ConcurrentHashMap<>();

    private static Method method(Class<?> type, String name) {
        return METHODS.computeIfAbsent(type, key -> new java.util.concurrent.ConcurrentHashMap<>()).computeIfAbsent(name, key -> {
            try {
                return java.util.Optional.of(type.getMethod(key));
            } catch (NoSuchMethodException missing) {
                return java.util.Optional.empty();
            }
        }).orElse(null);
    }

    private static Object call(Object target, String name) throws ReflectiveOperationException {
        Method getter = method(target.getClass(), name);
        if (getter == null) throw new NoSuchMethodException(target.getClass().getName() + "." + name);
        return getter.invoke(target);
    }

    /** Russian description of the win condition, "" when unknown. */
    @Override
    public String goal() {
        try {
            Object api = instance.invoke(null);
            if (api == null) return "";
            Object options = call(api, "getOptions");
            Object win = call(options, "getWinCondition");
            if (win == null) return "";
            String type = win.getClass().getSimpleName();
            if (type.equals("Cards")) {
                int count = (int) call(win, "getCards");
                return count <= 1 ? "Карточка" : "Карточек: " + count;
            }
            if (type.equals("Infinite")) return "Бесконечный";
            if (type.equals("ReplaceGoals")) return "Замена целей";
            return type;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            return "";
        }
    }

    /** All Bingo teams that have members right now. */
    @Override
    public List<Team> allTeams() {
        return teamByPlayer.values().stream().distinct().toList();
    }

    @Override
    public dev.minihub.questwire.ItogiData.Label label(net.minecraft.server.MinecraftServer server, String objective, String item) {
        return BingoObjectivePool.label(server, objective, item);
    }

    @Override
    public String teamLabel(String teamId) {
        return ItogiText.bingoTeam(teamId);
    }

    @Override
    public Sample sample() throws ReflectiveOperationException {
        Object api = instance.invoke(null);
        if (api == null) {
            teamByPlayer = Map.of();
            return null;
        }
        updateTeams(api);
        Object currentGame = game.invoke(api);
        Object card = activeCard.invoke(cards.invoke(api));
        if (card == null) return null;
        UUID id = (UUID) cardId.invoke(card);
        if (id == null) return null;
        Object state = gameState.invoke(currentGame);
        boolean playing = playingState.equals(state);
        boolean inGameWorlds = playing || countdownState.equals(state) || postgameState.equals(state)
            || nextRoundState.equals(state);
        UUID currentId = playing ? (UUID) gameId.invoke(currentGame) : null;
        return new Sample(id + ":" + cardSeed.invoke(card), currentId == null ? "" : currentId.toString(), playing, inGameWorlds);
    }
}
