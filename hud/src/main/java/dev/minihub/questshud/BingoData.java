package dev.minihub.questshud;

import java.util.List;
import java.util.UUID;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

/** Plain copies of the Bingo client state (read through reflection by {@link BingoBridge}); no Bingo classes leak out. */
final class BingoData {
    private BingoData() {}

    enum Phase { LOBBY, LIVE, OVER }

    /** One card cell. captured = team keys in capture order; seconds = capture time (-1 unknown). */
    record Tile(String id, ItemStack stack, List<ItemStack> cycle, Object itemHandle, String itemId, String advancement,
            Component name, List<Component> lore, boolean hidden, boolean locked, float progress, List<String> captured,
            long updatedMs, boolean achieved, boolean itemAction) {}

    record Team(String key, int color, Component name, String plainName, List<UUID> playerIds, List<String> playerNames,
            int size, List<Tile> tiles, int items, int lines) {
        Tile tile(int col, int row) {
            int i = row * size + col;
            return i >= 0 && i < tiles.size() ? tiles.get(i) : null;
        }

        /** Captured by this card's team: Bingo marks it on the card image (isAchieved) and may list the team keys. */
        boolean has(Tile t) { return t != null && (t.achieved() || t.captured().contains(key)); }
    }

    record Feed(long seconds, String teamKey, Component text, String type, String itemId) {}

    record Vote(UUID id, Component title, int votes, boolean selected) {}

    record Ready(String status, long remainingSec, int readyPlayers, int totalPlayers, Component title, Component subtitle,
            boolean canSendReady, boolean isReady, boolean running, List<Vote> votes) {}

    /** durationSec -1 = did not finish. */
    record Score(int index, String teamKey, Component name, int items, int lines, int cards, Component scoreText, long durationSec) {}

    record Over(Object identity, Component title, Component subtitle, String winner, long durationSec, boolean isWinner,
            long winStreak, long bestWinStreak, boolean bestStreakNew, int captured, int bestCaptured, boolean bestCapturedNew,
            boolean bestTime, long prevBestSec, long seed, List<Score> scores, boolean voteAvailable, List<Team> cards) {}

    record Snapshot(Phase phase, List<Team> teams, String myTeam, long ingameSec, long remainingSec, List<Feed> feed,
            Ready ready, Over over) {
        Team team(String key) {
            if (key != null) for (var t : teams) if (t.key().equals(key)) return t;
            return null;
        }

        /** The player's own team. Own engine: strictly that, null for a player without a team (never somebody else's card). */
        Team mine() {
            var t = team(myTeam);
            return t != null || BingoBridge.engine() ? t : teams.isEmpty() ? null : teams.get(0);
        }
    }
}
