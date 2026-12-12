package dev.minihub.quests.engine;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Read-only snapshot of the engine ({@link Engine#view()}), rebuilt when something changes and once a second.
 * matchId "" = no match yet. remainingSec -1 = no time limit. phaseSecondsLeft: COUNTDOWN until the start, OVER until
 * the lobby, else 0. teams: all presets in the lobby, the playing teams otherwise. cells: empty in the lobby, else 25
 * row by row. winner: team key, "" = none (yet).
 */
public record MatchView(Engine.Phase phase, String matchId, long seed, int elapsedSec, int remainingSec, int phaseSecondsLeft,
                        String goal, boolean lockout, List<TeamView> teams, List<CellView> cells, String winner) {
    static final MatchView EMPTY = new MatchView(Engine.Phase.LOBBY, "", 0, 0, -1, 0, "", false, List.of(), List.of(), "");

    /** place: 1.. when the match is over, else 0. */
    public record TeamView(String key, String name, int rgb, List<UUID> members, List<String> memberNames, int cells,
                           int lines, int place) {}

    /**
     * index: 0..24 (row * 5 + column). name "" = use the item's own name (see {@link Engine#cellName}).
     * captured: team keys in capture order. capturers: team key -> player who captured it for that team.
     */
    public record CellView(int index, String id, CellPool.Kind kind, String itemId, List<String> items, int count,
                           String name, String lore, List<String> captured, String lockedBy, Map<String, UUID> capturers) {
        public boolean capturedBy(String team) { return captured.contains(team); }
    }

    public TeamView team(String key) {
        for (TeamView team : teams) if (team.key().equals(key)) return team;
        return null;
    }

    public TeamView teamOf(UUID player) {
        for (TeamView team : teams) if (team.members().contains(player)) return team;
        return null;
    }
}
