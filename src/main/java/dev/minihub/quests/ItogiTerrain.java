package dev.minihub.quests;

import dev.minihub.questwire.ItogiData;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.MapColor;

/**
 * Top-down colours of visited chunks in every dimension, like a vanilla map. Chunks are queued when first visited
 * (plus a 1-chunk ring around them) and captured a few at a time, only while loaded (nothing is ever loaded for this),
 * (about {@link #BUDGET_NANOS} per tick) so the server never freezes.
 * Dimensions with a ceiling (Nether) are scanned below the bedrock roof; void in the End stays transparent (id 0).
 */
final class ItogiTerrain {
    static final long BUDGET_NANOS = 5_000_000L;
    /** Time allowed at match end for chunks still queued (only loaded ones are captured). */
    static final long FINISH_BUDGET_NANOS = 20_000_000L;
    /**
     * Hard cap so a very long match stays under the 600 KB budget: real terrain gzips to about 110 bytes a chunk,
     * so 4000 chunks are about 440 KB plus about 90 KB for the rest of an 8-player hour. Ring chunks stop at 3000,
     * the rest is kept for visited chunks.
     */
    static final int MAX_CHUNKS = 4000;
    /** Where the scan starts in dimensions with a ceiling (the Nether roof is at 127). */
    static final int CEILING_SCAN_Y = 120;

    private record Job(ResourceKey<Level> dimension, int cx, int cz, boolean visited) {}

    private final ArrayDeque<Job> queue = new ArrayDeque<>();
    private final List<ItogiData.TerrainChunk> done = new ArrayList<>();
    private final Set<String> seen = new HashSet<>();
    private final Set<String> captured = new HashSet<>();

    void clear() {
        queue.clear();
        done.clear();
        seen.clear();
        captured.clear();
    }

    /** Queues a visited chunk and its 8 neighbours (neighbours only if loaded when captured). */
    void enqueueVisited(ResourceKey<Level> dimension, int cx, int cz) {
        add(new Job(dimension, cx, cz, true));
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (dx != 0 || dz != 0) add(new Job(dimension, cx + dx, cz + dz, false));
            }
        }
    }

    private void add(Job job) {
        if (seen.size() >= MAX_CHUNKS * 3) return;
        String key = job.dimension().identifier() + ":" + job.cx() + ":" + job.cz();
        if (!seen.add(key)) {
            // Already queued as a ring chunk: queue it again at the front so it is captured while still loaded.
            if (job.visited()) queue.addFirst(job);
            return;
        }
        if (job.visited()) queue.addFirst(job);
        else queue.add(job);
    }

    boolean pending() {
        return !queue.isEmpty();
    }

    List<ItogiData.TerrainChunk> chunks() {
        return List.copyOf(done);
    }

    int count() {
        return done.size();
    }

    /** Captures queued chunks until the time budget is used. */
    void tick(MinecraftServer server, long budgetNanos) {
        if (server == null || queue.isEmpty()) return;
        long until = System.nanoTime() + budgetNanos;
        while (!queue.isEmpty() && System.nanoTime() < until && done.size() < MAX_CHUNKS) {
            var job = queue.poll();
            String dimension = job.dimension().identifier().toString();
            String key = dimension + ":" + job.cx() + ":" + job.cz();
            if (captured.contains(key)) continue;
            // Ring chunks stop at three quarters of the cap so visited chunks of a long match still fit.
            if (!job.visited() && done.size() >= MAX_CHUNKS * 3 / 4) continue;
            ServerLevel level = server.getLevel(job.dimension());
            if (level == null) continue;
            try {
                var chunk = load(level, job);
                if (chunk == null) continue;
                done.add(new ItogiData.TerrainChunk(dimension, job.cx(), job.cz(), colors(level, chunk)));
                captured.add(key);
            } catch (RuntimeException failure) {
                QuestsMod.LOG.debug("Could not capture terrain of chunk {} {}", job.cx(), job.cz(), failure);
            }
        }
    }

    /** Never loads chunks: a chunk that is not loaded any more when its turn comes is skipped. */
    private static ChunkAccess load(ServerLevel level, Job job) {
        return level.getChunkSource().getChunkNow(job.cx(), job.cz());
    }

    static String colors(ServerLevel level, ChunkAccess chunk) {
        byte[] out = new byte[256];
        int baseX = chunk.getPos().getMinBlockX(), baseZ = chunk.getPos().getMinBlockZ();
        boolean ceiling = level.dimensionType().hasCeiling();
        int[] previousRow = new int[16];
        var pos = new BlockPos.MutableBlockPos();
        for (int z = 0; z < 16; z++) {
            for (int x = 0; x < 16; x++) {
                int y = ceiling ? belowCeiling(level, chunk, baseX + x, baseZ + z, pos)
                    : chunk.getHeight(Heightmap.Types.WORLD_SURFACE, x, z);
                MapColor color = MapColor.NONE;
                var state = chunk.getBlockState(pos.set(baseX + x, y, baseZ + z));
                while (y > level.getMinY()) {
                    state = chunk.getBlockState(pos.set(baseX + x, y, baseZ + z));
                    color = state.getMapColor(level, pos);
                    if (color != MapColor.NONE) break;
                    y--;
                }
                if (color == MapColor.NONE) {
                    // Void (End islands edge, holes to the bottom): transparent.
                    previousRow[x] = y;
                    out[z * 16 + x] = 0;
                    continue;
                }
                MapColor.Brightness brightness;
                if (!state.getFluidState().isEmpty() && state.getFluidState().is(FluidTags.WATER)) {
                    int depth = 0;
                    while (depth < 10 && y - depth > level.getMinY()
                        && !chunk.getBlockState(pos.set(baseX + x, y - depth - 1, baseZ + z)).getFluidState().isEmpty()) depth++;
                    double shade = depth * 0.1 + ((x + z) & 1) * 0.2;
                    brightness = shade < 0.5 ? MapColor.Brightness.HIGH : shade > 0.9 ? MapColor.Brightness.LOW : MapColor.Brightness.NORMAL;
                } else {
                    int north = z == 0 ? y : previousRow[x];
                    brightness = y > north ? MapColor.Brightness.HIGH : y < north ? MapColor.Brightness.LOW : MapColor.Brightness.NORMAL;
                }
                previousRow[x] = y;
                out[z * 16 + x] = color.getPackedId(brightness);
            }
        }
        return Base64.getEncoder().encodeToString(out);
    }

    /**
     * Start height for a column under a roof: from {@link #CEILING_SCAN_Y} go down through solid blocks to the
     * first air gap, then the caller scans further down to the first block with a map colour (netherrack, lava,
     * soul sand...). A column that is solid all the way shows the block at the start height.
     */
    private static int belowCeiling(ServerLevel level, ChunkAccess chunk, int bx, int bz, BlockPos.MutableBlockPos pos) {
        int start = Math.min(CEILING_SCAN_Y, level.getMaxY() - 1);
        int y = start;
        while (y > level.getMinY() && !chunk.getBlockState(pos.set(bx, y, bz)).isAir()) y--;
        return y <= level.getMinY() ? start : y;
    }
}
