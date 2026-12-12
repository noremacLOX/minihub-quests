package dev.minihub.questwire;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Post-match data contract ("itogi"). Plain records, serialized with Gson as gzip JSON.
 * Owner of changes: task A (server). Any change must be agreed with the round lead first.
 * Distances are in blocks, damage_taken in HP (2 HP = 1 heart), times in seconds since match start,
 * colours are 0xRRGGBB. Coordinates are block coordinates.
 */
public final class ItogiData {
    private ItogiData() {}

    /** Stat keys used in {@link Player#stats()} and {@link Team#stats()} and {@link Profile#totals()}. */
    public static final class Stat {
        private Stat() {}
        public static final String WALK = "walk", SPRINT = "sprint", CROUCH = "crouch", SWIM = "swim",
            UNDERWATER = "underwater", ON_WATER = "on_water", BOAT = "boat", HORSE = "horse", PIG = "pig",
            MINECART = "minecart", ELYTRA = "elytra", CLIMB = "climb", FALL = "fall", FLY = "fly",
            DISTANCE = "distance", DEATHS = "deaths", MOB_KILLS = "mob_kills", DAMAGE_TAKEN = "damage_taken",
            BLOCKS_MINED = "blocks_mined", JUMPS = "jumps", CHUNKS = "chunks", FARTHEST = "farthest",
            CELLS = "cells", COINS = "coins", QUESTS = "quests",
            /** Distance on any mount except minecart and boat: horse, pig, strider, happy ghast, nautilus (blocks). Newer archives only. */
            RIDING = "riding";
    }

    /** Twenty distinct player colours, assigned in join order. Index 0..19. */
    public static final int[] PALETTE = {
        0xFF5555, 0x55AAFF, 0xFFD23F, 0x55FF88, 0xC77DFF, 0xFF9F43, 0x48DBDB, 0xFF7EB6, 0xA3E048, 0x8C7BFF,
        0xFF6F59, 0x2EC4B6, 0xF7F052, 0xB5838D, 0x6DD3CE, 0xE76F51, 0x9EF01A, 0xF15BB5, 0x00BBF9, 0xFEE440
    };

    /** One match, everything the HUD needs. */
    public record Match(String id, long startedAt, int durationSec, String goal, String mode, boolean completed,
                        int spawnX, int spawnZ, List<Team> teams, List<Player> players, List<Track> tracks,
                        List<ChunkVisit> chunks, List<Event> events, List<TeamPoint> race, List<TerrainChunk> terrain,
                        List<Cell> cells, List<CoinGain> coinLog) {
        public Match(String id, long startedAt, int durationSec, String goal, String mode, boolean completed,
                     int spawnX, int spawnZ, List<Team> teams, List<Player> players, List<Track> tracks,
                     List<ChunkVisit> chunks, List<Event> events, List<TeamPoint> race, List<TerrainChunk> terrain,
                     List<Cell> cells) {
            this(id, startedAt, durationSec, goal, mode, completed, spawnX, spawnZ, teams, players, tracks, chunks, events,
                race, terrain, cells, null);
        }
    }

    /**
     * One coin movement during the match (the coin ledger). t: second since match start. amount: positive for a gain,
     * negative for a purchase. kind: "quest", "bingo" (place or participation reward), "operator" (given by command),
     * "shop" (purchase). after: the player's coin balance right after this movement, null when unknown (older
     * archives; the client then counts from 0 and marks the balances as approximate). label: ready Russian text (quest name, reward name, product name). Older archived matches have
     * coinLog == null.
     */
    public record CoinGain(int t, UUID player, int amount, String kind, String label, Integer after) {
        /** A movement without a known balance (older archives). */
        public CoinGain(int t, UUID player, int amount, String kind, String label) { this(t, player, amount, kind, label, null); }
    }

    /**
     * One Bingo card cell of the match (all 25, captured or not). item: registry id ("minecraft:dead_bush").
     * capturedBy: team ids that captured it (empty = nobody). firstPlayer: who captured it first, null if nobody.
     * t: second of the first capture, -1 if nobody. Older archived matches may have cells == null.
     */
    public record Cell(String item, List<String> capturedBy, UUID firstPlayer, int t, Label label) {
        /** A cell without Bingo's display (older code, Bingo unreachable). */
        public Cell(String item, List<String> capturedBy, UUID firstPlayer, int t) { this(item, capturedBy, firstPlayer, t, null); }
    }

    /**
     * How Bingo shows an objective, stored with the match so it can be read later without Bingo. name: the display
     * name as chat component JSON (translated by the client, amounts already filled in); icon: item registry id.
     * Both optional. Keyed by Cell.item / Event.item (registry id for item cells, the objective id otherwise).
     */
    public record Label(String name, String icon) {}

    /**
     * All-time statistics of Bingo cells over the whole archive (idea 18).
     * appeared: matches where the item was on the card; completed: matches where at least one team captured it;
     * missed = appeared - completed; avgT: average first-capture second over completed matches, -1 if none;
     * topPlayer/topCount: who captured it first most often. matches: archived matches that have cell data.
     * Per-player request (CELLS arg = uuid): only matches he played; appeared = on his cards, closedSelf = he closed it first,
     * closedTeam = his team closed it (not him), missed = not closed by his team, avgT = average second of his own closes.
     */
    public record CellStat(String item, int appeared, int completed, int missed, int avgT, String topPlayer, int topCount, Label label,
                           int closedSelf, int closedTeam) {
        public CellStat(String item, int appeared, int completed, int missed, int avgT, String topPlayer, int topCount, Label label) {
            this(item, appeared, completed, missed, avgT, topPlayer, topCount, label, 0, 0);
        }
        public CellStat(String item, int appeared, int completed, int missed, int avgT, String topPlayer, int topCount) {
            this(item, appeared, completed, missed, avgT, topPlayer, topCount, null, 0, 0);
        }
    }

    public record CellStats(int matches, List<CellStat> cells) {}

    /** place: 1-based, 0 = unknown. color = team colour from Bingo. */
    public record Team(String id, String name, int color, int place, int cells, List<UUID> members,
                       Map<String, Long> stats) {}

    /**
     * color = PALETTE entry. teamId may be "" for a player without a team. farX/farZ: farthest point from spawn.
     * detail: breakdown for drill-down tiles, null in old archives. Keys: "blocks_mined" (block id -> count),
     * "mob_kills" (entity type id -> count), "deaths" (killer entity type id, else damage type id, e.g.
     * "minecraft:zombie", "minecraft:fall" -> count). Keep each inner map to the top 30 entries.
     */
    public record Player(UUID id, String name, int color, String teamId, int place, int cells, int coins,
                         int farX, int farZ, Map<String, Long> stats, Map<String, Map<String, Long>> detail) {}

    /** One continuous segment in one dimension. Arrays have equal length. Sampled every 2 s. */
    public record Track(UUID player, String dimension, int[] t, int[] x, int[] y, int[] z) {}

    /** First visitor of a chunk. */
    public record ChunkVisit(String dimension, int cx, int cz, UUID player, int t) {}

    /**
     * kind: DEATH, CELL, TELEPORT, QUEST, SABOTAGE, SCAN, DIMENSION, LEAD, FINISH, STRUCTURE, JOIN, LEAVE.
     * JOIN: actor joined the match after it started (t > 0), item = team id, text = "присоединился на 12:40" (rejoin: "вернулся на 12:40").
     * LEAVE: actor disconnected mid-match (text "вышел"); a later JOIN means rejoined. Players present at start get no JOIN.
     * STRUCTURE: actor = first player who came near it (or null), x/y/z = structure position, item = structure id
     * ("minecraft:village_plains"), text = Russian name ("Деревня").
     * target: victim for SABOTAGE, null otherwise. item: registry id for CELL ("minecraft:dead_bush"), shop id for
     * SABOTAGE/SCAN, quest id for QUEST, "" otherwise. text: ready Russian line for the UI.
     * coins: price paid (SABOTAGE/SCAN) or reward (QUEST), 0 otherwise.
     */
    public record Event(int t, String kind, UUID actor, UUID target, String dimension, int x, int y, int z,
                        String item, int coins, String text) {}

    /** Cell count of a team at time t; one point per change plus t=0 and the final time. */
    public record TeamPoint(String teamId, int t, int cells) {}

    /** Top-down colours of one visited chunk: 256 packed MapColor ids (id * 4 + brightness), row-major z then x, base64. */
    public record TerrainChunk(String dimension, int cx, int cz, String colors) {}

    /** Line of the history list. */
    public record Header(String id, long startedAt, int durationSec, String goal, String winnerName, int winnerColor,
                         int players, boolean mine) {}

    public record Index(List<Header> matches, int keep) {}

    /**
     * All-time profile of a player, computed from the stored archive.
     * records: best single-match value per stat key. ranks: place among all players per key ("wins", "distance").
     * favoriteItem: registry id of the most often captured Bingo cell, favoriteCount how often.
     */
    public record Profile(UUID id, String name, int matches, int wins, int bestStreak, Map<String, Long> totals,
                          Map<String, Long> records, String favoriteItem, int favoriteCount, List<Integer> lastCells,
                          Map<String, Integer> ranks) {}
}
