package dev.minihub.quests;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import net.fabricmc.loader.api.FabricLoader;

/**
 * All-time totals per player for titles, in config/minihub-quests/titles.json. Unlike the match archive it is never
 * pruned: every match id is counted once. Only touched on the ItogiArchive IO thread; {@link Snapshot} is immutable.
 */
final class TitleBoard {
    /** One player's result in one match (win = first place). */
    record Played(UUID id, String name, boolean win, long cells, Map<String, Long> stats) {}

    record Entry(String name, int matches, int wins, int bestStreak, long cells, Map<String, Long> totals) {
        static final Entry EMPTY = new Entry("", 0, 0, 0, 0, Map.of());

        long total(String... keys) {
            long sum = 0;
            for (String key : keys) sum += totals.getOrDefault(key, 0L);
            return sum;
        }
    }

    /** holders: title id -> the player who holds it now. */
    record Snapshot(Map<UUID, Entry> players, Map<String, UUID> holders) {
        static final Snapshot EMPTY = new Snapshot(Map.of(), Map.of());

        Entry entry(UUID id) { return players.getOrDefault(id, Entry.EMPTY); }
    }

    private static final class Row {
        String name = "";
        int matches, wins, streak, bestStreak;
        long cells;
        Map<String, Long> totals = new TreeMap<>();
    }

    private static final class Stored {
        Set<String> counted = new LinkedHashSet<>();
        Map<String, Row> players = new HashMap<>();
        Map<String, String> holders = new HashMap<>();
    }

    private static Stored stored = new Stored();
    private static boolean dirty;
    /** The file exists but could not be read (locked, disk error): never overwrite it, it may hold matches the archive pruned. */
    private static boolean unreadable;

    private TitleBoard() {}

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("minihub-quests").resolve("titles.json");
    }

    static void load() {
        stored = new Stored();
        dirty = false;
        unreadable = false;
        try {
            // A zero-length file (a write cut short) holds nothing: start again as if it was not there.
            var read = Files.exists(file()) && Files.size(file()) == 0 ? null : QuestAccounts.readJson(file(), Stored.class);
            if (read != null) stored = read;
        } catch (java.nio.charset.CharacterCodingException failure) {
            setAside(failure);
        } catch (IOException failure) {
            unreadable = Files.exists(file());
            QuestsMod.LOG.error("Could not read {}, titles use the archive only until the next start and the file is left alone", file(), failure);
        } catch (RuntimeException failure) {
            setAside(failure);
        }
        if (stored.counted == null) stored.counted = new LinkedHashSet<>();
        if (stored.players == null) stored.players = new HashMap<>();
        if (stored.holders == null) stored.holders = new HashMap<>();
    }

    /** Not JSON (or not text) any more: keep the file aside under a name of its own and start again from the archive. */
    private static void setAside(Exception failure) {
        QuestsMod.LOG.error("{} is damaged, titles start from the archive only", file(), failure);
        try {
            Files.move(file(), file().resolveSibling("titles.broken-" + System.currentTimeMillis() + ".json"));
        } catch (IOException | RuntimeException moveFailure) {
            unreadable = true;
            QuestsMod.LOG.warn("Could not move the damaged titles file, it is left alone", moveFailure);
        }
    }

    /** Adds a match once (chronological order keeps the win streaks right). Returns false when it was counted already. */
    static boolean count(String matchId, List<Played> players) {
        if (!stored.counted.add(matchId)) return false;
        for (var played : players) {
            if (played.id() == null) continue;
            var row = stored.players.computeIfAbsent(played.id().toString(), key -> new Row());
            if (played.name() != null && !played.name().isBlank()) row.name = played.name();
            row.matches++;
            row.cells += played.cells();
            if (played.win()) {
                row.wins++;
                row.streak++;
                row.bestStreak = Math.max(row.bestStreak, row.streak);
            } else {
                row.streak = 0;
            }
            if (row.totals == null) row.totals = new TreeMap<>();
            if (played.stats() != null) played.stats().forEach((key, value) -> row.totals.merge(key, value, Long::sum));
        }
        dirty = true;
        return true;
    }

    /** Works out who holds each top title, writes the file when something changed and returns the immutable snapshot. */
    static Snapshot snapshot() {
        var players = new HashMap<UUID, Entry>();
        stored.players.forEach((key, row) -> {
            try {
                players.put(UUID.fromString(key), new Entry(row.name == null ? "" : row.name, row.matches, row.wins, row.bestStreak,
                    row.cells, row.totals == null ? Map.of() : Map.copyOf(row.totals)));
            } catch (IllegalArgumentException invalid) {
                QuestsMod.LOG.warn("Ignoring a titles entry with a bad player id {}", key);
            }
        });
        var holders = new HashMap<String, UUID>();
        for (var top : Titles.TOP) {
            UUID previous = null;
            try {
                String old = stored.holders.get(top.id());
                if (old != null) previous = UUID.fromString(old);
            } catch (IllegalArgumentException invalid) {
                // forgotten, the lowest id wins a tie
            }
            long best = 0;
            UUID winner = null;
            for (var entry : players.entrySet()) {
                var value = entry.getValue();
                if (value.matches() < Titles.MIN_MATCHES) continue;
                long amount = top.value().applyAsLong(value);
                if (amount <= 0) continue;
                boolean better = winner == null || amount > best;
                if (!better && amount == best) {
                    better = !winner.equals(previous) && (entry.getKey().equals(previous) || entry.getKey().compareTo(winner) < 0);
                }
                if (better) {
                    best = amount;
                    winner = entry.getKey();
                }
            }
            if (winner != null) holders.put(top.id(), winner);
            String text = winner == null ? null : winner.toString();
            if (!java.util.Objects.equals(text, stored.holders.get(top.id()))) {
                if (text == null) stored.holders.remove(top.id());
                else stored.holders.put(top.id(), text);
                dirty = true;
            }
        }
        if (dirty && !unreadable) {
            try {
                QuestAccounts.writeJson(file(), stored);
                dirty = false;
            } catch (IOException | RuntimeException failure) {
                QuestsMod.LOG.error("Could not save {}", file(), failure);
            }
        }
        return new Snapshot(Map.copyOf(players), Map.copyOf(holders));
    }
}
