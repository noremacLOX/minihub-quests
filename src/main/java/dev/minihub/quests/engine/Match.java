package dev.minihub.quests.engine;

import dev.minihub.questwire.EngineWire;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.core.BlockPos;
import net.minecraft.stats.Stat;
import net.minecraft.world.item.Item;

/** One match of the own engine: card, line-up and captures. Not persisted (a restart returns to the lobby). */
final class Match {
    static final int[][] LINES = lines();

    final String id = UUID.randomUUID().toString();
    final long seed;
    final int number;
    final BlockPos centre;
    final String goal;
    final int goalLines;
    final boolean fullCard, lockout;
    final int timeLimitSec;
    final List<Slot> cells = new ArrayList<>();
    final List<Side> teams = new ArrayList<>();
    final List<EngineWire.Feed> feed = new ArrayList<>();
    /** Player -> stat / score baselines per cell index (taken at the start, or when first seen). */
    final Map<UUID, int[]> baselines = new HashMap<>();
    /** Players already set up for the live match (inventory cleared, advancements revoked). */
    final Set<UUID> prepared = new HashSet<>();
    long liveTick = -1;
    int endSecond = -1;
    boolean everLive;
    String winner = "";
    Engine.Result result;

    static final class Slot {
        final int index;
        final CellPool.Def def;
        Item item;
        List<Item> items = List.of();
        Stat<?> stat;
        AdvancementHolder advancement;
        final List<String> captured = new ArrayList<>();
        final Map<String, UUID> capturers = new LinkedHashMap<>();
        String lockedBy = "";

        Slot(int index, CellPool.Def def) {
            this.index = index;
            this.def = def;
        }
    }

    static final class Side {
        final TeamPreset preset;
        final List<UUID> members = new ArrayList<>();
        final Map<UUID, String> names = new LinkedHashMap<>();
        BlockPos start;
        int cells, lines, place;
        /** Engine-wide capture sequence number of this team's last capture (tie-break: lower ranks higher). */
        long lastCapture = Long.MAX_VALUE;

        Side(TeamPreset preset) { this.preset = preset; }
    }

    Match(long seed, int number, BlockPos centre, EngineConfig config) {
        this.seed = seed;
        this.number = number;
        this.centre = centre;
        goal = config.goalText();
        goalLines = config.goalLines;
        fullCard = config.fullCard;
        lockout = config.lockout;
        timeLimitSec = config.timeLimitMin * 60;
    }

    Side side(String key) {
        for (Side side : teams) if (side.preset.key.equals(key)) return side;
        return null;
    }

    Side sideOf(UUID player) {
        for (Side side : teams) if (side.members.contains(player)) return side;
        return null;
    }

    int lines(String team) {
        int count = 0;
        for (int[] line : LINES) {
            boolean full = true;
            for (int index : line) full &= cells.get(index).captured.contains(team);
            if (full) count++;
        }
        return count;
    }

    /** Lines this team can still complete: none of their cells is locked by another team. */
    int reachableLines(String team) {
        int count = 0;
        for (int[] line : LINES) {
            boolean open = true;
            for (int index : line) {
                var lock = cells.get(index).lockedBy;
                open &= lock.isEmpty() || lock.equals(team);
            }
            if (open) count++;
        }
        return count;
    }

    boolean reached(Side side) {
        return fullCard ? side.cells >= cells.size() : side.lines >= goalLines;
    }

    boolean canStillReach(Side side) {
        if (!lockout) return cells.stream().anyMatch(slot -> !slot.captured.contains(side.preset.key));
        if (fullCard) return cells.stream().allMatch(slot -> slot.lockedBy.isEmpty() || slot.lockedBy.equals(side.preset.key));
        return reachableLines(side.preset.key) >= goalLines;
    }

    private static int[][] lines() {
        var lines = new ArrayList<int[]>();
        for (int r = 0; r < 5; r++) lines.add(new int[]{r * 5, r * 5 + 1, r * 5 + 2, r * 5 + 3, r * 5 + 4});
        for (int c = 0; c < 5; c++) lines.add(new int[]{c, c + 5, c + 10, c + 15, c + 20});
        lines.add(new int[]{0, 6, 12, 18, 24});
        lines.add(new int[]{4, 8, 12, 16, 20});
        return lines.toArray(int[][]::new);
    }
}
