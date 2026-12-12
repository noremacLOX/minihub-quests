package dev.minihub.quests;

import java.io.Closeable;
import java.io.IOException;
import java.time.Duration;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.UUID;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stat;

final class QuestRounds {
    enum Mode {
        SHARED("Общая гонка"), PERSONAL("Личные карточки"), LEGACY("Одинаковые для всех"), TEAM("По командам");

        final String label;

        Mode(String label) {
            this.label = label;
        }
    }

    static final String STANDALONE = "standalone";
    private static final int CARD_SIZE = 9;
    private final Path directory = FabricLoader.getInstance().getConfigDir().resolve("minihub-quests");
    private final Path path = directory.resolve("round.json");
    private final Path settingsPath = directory.resolve("settings.json");
    private Round round = newRound(STANDALONE, "", "", Mode.SHARED, List.of(), Map.of(), null);
    private Mode nextMode = Mode.SHARED;
    private RoundSource bingo;
    private Closeable bingoEndListener;
    private RoundSource.FinalResult finishedResult;
    private final BingoRoundStats stats = new BingoRoundStats();
    private BingoRoundStats.Report pendingReport;
    private MinecraftServer server;
    private boolean playing;
    private boolean gameWorldsOpen;
    private boolean failedRead;
    private boolean warned;
    private int nextSaveAttempt;

    static final String MOST_CELLS = "bingo-most-cells";
    static final String PARTICIPATION = "bingo-participation";

    record Winner(UUID player, String name) {}

    record Prize(String round, String quest, UUID player, int coins, boolean perPlayer) {
        String receipt() {
            return round + "/" + quest + (perPlayer || podium() ? "/" + player : "");
        }

        boolean podium() { return quest.startsWith("bingo-place-") || quest.equals(MOST_CELLS) || quest.equals(PARTICIPATION); }
    }

    private record Settings(Mode mode) {}

    record Round(String id, String bingoCard, String playedGame, List<String> quests, Mode mode,
            List<String> pool, Map<String, Winner> winners, Map<String, Prize> pending, String podiumGame, BingoRoundStats.Snapshot lastMatch) {
        Round {
            if (!STANDALONE.equals(id)) UUID.fromString(id);
            quests = List.copyOf(quests);
            if (bingoCard == null || playedGame == null || quests.isEmpty() || quests.size() > CARD_SIZE
                    || new HashSet<>(quests).size() != quests.size()) {
                throw new IllegalArgumentException("Invalid quest round");
            }
            if (quests.contains("waterfall")) {
                var replacement = new ArrayList<>(quests);
                int slot = replacement.indexOf("waterfall");
                String next = currentPool().stream().filter(quest -> !replacement.contains(quest)).findFirst().orElseThrow();
                replacement.set(slot, next);
                quests = List.copyOf(replacement);
            }
            mode = mode == null ? Mode.LEGACY : mode;
            pool = pool == null ? currentPool() : List.copyOf(pool);
            winners = winners == null ? Map.of() : Map.copyOf(winners);
            pending = pending == null ? Map.of() : Map.copyOf(pending);
        }

        List<Quest> entries(String scope) {
            List<String> draw = quests;
            if (!scope.isEmpty()) {
                long seed = id.hashCode();
                if (!STANDALONE.equals(id)) {
                    UUID key = UUID.fromString(id);
                    seed = key.getMostSignificantBits() ^ Long.rotateLeft(key.getLeastSignificantBits(), 23);
                }
                if (scope.startsWith("player:")) {
                    UUID player = UUID.fromString(scope.substring("player:".length()));
                    seed ^= player.getMostSignificantBits() ^ Long.rotateLeft(player.getLeastSignificantBits(), 17);
                } else {
                    UUID team = UUID.nameUUIDFromBytes(scope.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                    seed ^= team.getMostSignificantBits() ^ Long.rotateLeft(team.getLeastSignificantBits(), 17);
                }
                var shuffled = new ArrayList<>(pool);
                Collections.shuffle(shuffled, new Random(seed));
                draw = shuffled;
            }
            return resolveCard(draw, currentPool());
        }

        Round change(String game, Map<String, Winner> leaders, Map<String, Prize> unsettled) {
            return new Round(id, bingoCard, game, quests, mode, pool, leaders, unsettled, podiumGame, lastMatch);
        }
    }

    void load() {
        stats.start("");
        pendingReport = null;
        finishedResult = null;
        close();
        finishedResult = null;
        // Chosen once per server start: our own engine, or the Bingo mod when it is installed.
        bingo = dev.minihub.quests.engine.Engine.active() ? new EngineRoundSource() : BingoRoundSource.connect();
        warned = false;
        failedRead = false;
        nextSaveAttempt = 0;
        playing = false;
        gameWorldsOpen = false;
        try {
            Settings settings = QuestAccounts.readJson(settingsPath, Settings.class);
            nextMode = settings == null || settings.mode() == null ? Mode.SHARED : settings.mode();
            // «Одинаковые для всех» is gone from the admin panel: a saved LEGACY choice becomes the shared race.
            if (nextMode == Mode.LEGACY) {
                nextMode = Mode.SHARED;
                QuestAccounts.writeJson(settingsPath, new Settings(nextMode));
            }
            Round saved = QuestAccounts.readJson(path, Round.class);
            if (saved == null) {
                round = newRound(STANDALONE, "", "", nextMode, List.of(), Map.of(), null);
                QuestAccounts.writeJson(path, round);
            } else {
                round = saved;
            }
        } catch (IOException | RuntimeException error) {
            failedRead = true;
            QuestsMod.LOG.error("Could not initialize quest round {}", path, error);
        }
    }

    void startListening() {
        if (bingo == null || failedRead) return;
        try {
            bingoEndListener = bingo.onGameEnded(this::gameEnded);
        } catch (ReflectiveOperationException | LinkageError failure) {
            QuestsMod.LOG.warn("Could not listen for Bingo completion; using postgame polling", failure);
        }
    }

    void close() {
        if (bingoEndListener == null) return;
        try {
            bingoEndListener.close();
        } catch (IOException failure) {
            QuestsMod.LOG.warn("Could not unsubscribe from Bingo completion", failure);
        } finally {
            bingoEndListener = null;
        }
    }

    private void gameEnded(String id) {
        if (!round.playedGame().equals(id) || round.podiumGame().equals(id)) return;
        var result = bingo.finalResult(id);
        if (result != null && !settleBingo(result)) finishedResult = result;
    }

    Mode nextMode() {
        return nextMode;
    }

    boolean selectMode(Mode mode) {
        try {
            QuestAccounts.writeJson(settingsPath, new Settings(mode));
            if (nextMode != mode) QuestAdmin.changed();
            nextMode = mode;
            return true;
        } catch (IOException | RuntimeException error) {
            QuestsMod.LOG.error("Could not save the next quest mode", error);
            return false;
        }
    }

    Round current() {
        return round;
    }

    boolean playing() {
        return !failedRead && playing;
    }

    Duration timeRemaining() throws ReflectiveOperationException {
        if (bingo == null) throw new IllegalStateException("Bingo game timer is disconnected");
        return bingo.timeRemaining();
    }

    boolean gameWorldsOpen() {
        return !failedRead && gameWorldsOpen;
    }

    boolean includes(Quest quest) {
        var original = round.mode() == Mode.PERSONAL || round.mode() == Mode.TEAM ? round.pool() : round.quests();
        return original.contains(quest.id) || (original.stream().anyMatch(id -> Quest.byId(id) == null)
            && QuestAdmin.questEnabled(quest));
    }

    RoundSource.Team team(UUID player) {
        return bingo == null ? null : bingo.team(player);
    }

    String scope(ServerPlayer player) {
        if (round.mode() == Mode.TEAM) {
            var team = team(player.getUUID());
            if (team != null) return "team:" + team.id();
        } else if (round.mode() != Mode.PERSONAL) {
            return "";
        }
        return "player:" + player.getUUID();
    }

    boolean race(String scope) {
        return round.mode() == Mode.SHARED || scope.startsWith("team:");
    }

    private String winnerKey(String scope, Quest quest) {
        return scope.isEmpty() ? quest.id : scope + "/" + quest.id;
    }

    Winner otherWinner(ServerPlayer player, Quest quest) {
        String scope = scope(player);
        if (!race(scope)) return null;
        Winner winner = round.winners().get(winnerKey(scope, quest));
        return winner != null && !winner.player().equals(player.getUUID()) ? winner : null;
    }

    boolean reserve(ServerPlayer player, Quest quest) {
        String scope = scope(player);
        if (!race(scope) || !QuestsMod.entries(player).contains(quest)) return false;
        String key = winnerKey(scope, quest);
        Winner winner = round.winners().get(key);
        if (winner != null) return winner.player().equals(player.getUUID());
        var leaders = new LinkedHashMap<>(round.winners());
        leaders.put(key, new Winner(player.getUUID(), player.getName().getString()));
        var prize = new Prize(round.id(), quest.id, player.getUUID(), QuestAdmin.reward(quest), !scope.isEmpty());
        var unsettled = new LinkedHashMap<>(round.pending());
        unsettled.put(prize.receipt(), prize);
        return persist(round.change(round.playedGame(), leaders, unsettled));
    }

    List<Prize> prizes(UUID player) {
        return round.pending().values().stream().filter(prize -> prize.player().equals(player)).toList();
    }

    void acknowledge(List<Prize> paid) {
        if (paid.isEmpty()) return;
        var unsettled = new LinkedHashMap<>(round.pending());
        for (Prize prize : paid) unsettled.remove(prize.receipt());
        persist(round.change(round.playedGame(), round.winners(), unsettled));
    }

    boolean sync(int tick) {
        if (bingo == null || failedRead) return false;
        try {
            var sample = bingo.sample();
            if ((sample == null || !sample.playing()) && !round.playedGame().isEmpty()
                    && !round.playedGame().equals(round.podiumGame())) {
                if (finishedResult == null) finishedResult = bingo.finalResult(round.playedGame());
            }
            if (finishedResult != null) {
                if (!settleBingo(finishedResult)) {
                    playing = false;
                    return false;
                }
                finishedResult = null;
            }
            return observe(sample, tick);
        } catch (ReflectiveOperationException | LinkageError error) {
            playing = false;
            gameWorldsOpen = false;
            if (!warned) QuestsMod.LOG.warn("Could not read the current Bingo card", error);
            warned = true;
            return false;
        }
    }

    void observeParticipant(ServerPlayer player) {
        if (QuestsMod.canProgress(player) && team(player.getUUID()) != null) stats.remember(player);
    }

    void recordStat(ServerPlayer player, Stat<?> stat, int amount) {
        if (QuestsMod.canProgress(player) && team(player.getUUID()) != null) stats.record(player, stat, amount);
        MatchRecorder.stat(player, stat, amount);
    }

    RoundSource source() { return bingo; }

    void server(MinecraftServer server) { this.server = server; }

    BingoRoundStats.Snapshot lastMatch() { return round.lastMatch(); }

    void publishReport(MinecraftServer server) {
        var report = pendingReport;
        pendingReport = null;
        if (report == null) return;
        for (var player : server.getPlayerList().getPlayers()) {
            if (report.recipients().contains(player.getUUID())) report.messages().forEach(player::sendSystemMessage);
        }
    }

    private boolean settleBingo(RoundSource.FinalResult result) {
        var unsettled = new LinkedHashMap<>(round.pending());
        result.places().forEach((player, place) ->
            reserveBingoPrize(unsettled, "bingo-place-" + place, player, QuestAdmin.podiumReward(place)));
        int reward = QuestAdmin.mostCellsReward();
        int best = result.cells().values().stream().mapToInt(Integer::intValue).max().orElse(0);
        if (best > 0 && reward > 0) {
            result.cells().forEach((player, count) -> {
                if (count == best) reserveBingoPrize(unsettled, MOST_CELLS, player, reward);
            });
        }
        String game = round.playedGame();
        var participants = new HashSet<>(result.participants());
        if (result.completed()) {
            participants.addAll(stats.participants(game));
            int participation = QuestAdmin.participationReward();
            participants.forEach(player -> reserveBingoPrize(unsettled, PARTICIPATION, player, participation));
        }
        var snapshot = result.completed() ? stats.snapshot(game, participants, result.labels()) : round.lastMatch();
        if (!persist(new Round(round.id(), round.bingoCard(), game, round.quests(), round.mode(),
                round.pool(), round.winners(), unsettled, game, snapshot))) return false;
        if (result.completed() && !participants.isEmpty()) {
            var awards = unsettled.values().stream().filter(prize -> prize.podium() && prize.round().equals(round.id())).toList();
            pendingReport = BingoRoundStats.report(snapshot, awards, result.labels());
        }
        archive(game, result);
        return true;
    }

    private void archive(String game, RoundSource.FinalResult result) {
        if (!result.completed()) {
            MatchRecorder.abort(game);
            return;
        }
        try {
            var match = MatchRecorder.finish(game, result, round.mode().label);
            if (match != null && server != null) ItogiArchive.store(server, match);
        } catch (RuntimeException failure) {
            QuestsMod.LOG.error("Could not build the results of Bingo match {}", game, failure);
        }
    }

    private void reserveBingoPrize(Map<String, Prize> unsettled, String id, UUID player, int coins) {
        if (coins <= 0) return;
        var prize = new Prize(round.id(), id, player, coins, true);
        unsettled.putIfAbsent(prize.receipt(), prize);
    }

    boolean observe(RoundSource.Sample sample, int tick) {
        if (sample == null) {
            playing = false;
            gameWorldsOpen = false;
            return false;
        }
        gameWorldsOpen = sample.inGameWorlds();
        boolean changed = !sample.fingerprint().equals(round.bingoCard())
            || (!sample.game().isEmpty() && !round.playedGame().isEmpty() && !sample.game().equals(round.playedGame()));
        boolean rememberGame = !sample.game().isEmpty() && !sample.game().equals(round.playedGame());
        if (changed || rememberGame) {
            if (tick < nextSaveAttempt) {
                playing = false;
                gameWorldsOpen = false;
                return false;
            }
            String linked = bingo instanceof EngineRoundSource ? dev.minihub.quests.engine.Engine.matchQuestMode() : "";
            Mode mode = linked.isEmpty() ? nextMode : Mode.valueOf(linked.toUpperCase(java.util.Locale.ROOT));
            Round next = changed
                ? newRound(UUID.randomUUID().toString(), sample.fingerprint(), sample.game(), mode, round.quests(), round.pending(), round.lastMatch())
                : new Round(round.id(), round.bingoCard(), sample.game(), round.quests(), mode,
                    round.pool(), round.winners(), round.pending(), round.podiumGame(), round.lastMatch());
            if (!persist(next)) {
                playing = false;
                gameWorldsOpen = false;
                nextSaveAttempt = tick + 100;
                return false;
            }
            if (changed) QuestsMod.LOG.info("Dealt {} quests in {} mode for the new Bingo card", next.quests().size(), next.mode());
        }
        playing = sample.playing();
        if (playing) stats.start(round.playedGame());
        warned = false;
        return changed;
    }

    private boolean persist(Round next) {
        try {
            QuestAccounts.writeJson(path, next);
            round = next;
            return true;
        } catch (IOException | RuntimeException error) {
            QuestsMod.LOG.error("Could not save the current Bingo quest round", error);
            return false;
        }
    }

    static List<Quest> resolveCard(List<String> saved, List<String> fallback) {
        return java.util.stream.Stream.concat(saved.stream(), fallback.stream()).distinct().map(Quest::byId)
            .filter(Objects::nonNull).limit(CARD_SIZE).toList();
    }

    private static List<String> currentPool() {
        return java.util.Arrays.stream(Quest.values()).filter(QuestAdmin::questEnabled).map(quest -> quest.id).toList();
    }

    private static Round newRound(String id, String card, String game, Mode mode, List<String> previous,
            Map<String, Prize> pending, BingoRoundStats.Snapshot lastMatch) {
        var pool = currentPool();
        var allowed = new ArrayList<>(pool);
        var previousIds = new HashSet<>(previous);
        List<String> hand;
        do {
            Collections.shuffle(allowed);
            hand = new ArrayList<>(allowed.subList(0, Math.min(CARD_SIZE, allowed.size())));
        } while (pool.size() > CARD_SIZE && previousIds.equals(new HashSet<>(hand)));
        if (hand.size() > 1 && hand.equals(previous)) Collections.rotate(hand, 1);
        return new Round(id, card, game, hand, mode, pool, Map.of(), pending, "", lastMatch);
    }
}
