package dev.minihub.quests;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Pose;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

final class TeleportLanding {
    private static final int MIN_CAVE_Y = 30;
    private static final int LAVA_RADIUS = 5;

    static boolean rollCave(RandomSource random) { return random.nextInt(100) == 0; }

    static BlockPos ordinary(ServerLevel level, BlockPos column, LevelChunk chunk) {
        if (!level.dimensionType().hasCeiling()) {
            var surface = column.atY(surfaceY(column, chunk));
            return QuestShop.safe(level, surface) ? surface : null;
        }
        int ceiling = Math.min(level.getMaxY(), level.getMinY() + level.dimensionType().logicalHeight()) - 2;
        int preferred = Math.clamp(column.getY(), level.getMinY() + 1, ceiling);
        for (int offset = 0; offset <= 32; offset++) {
            var upper = column.atY(preferred + offset);
            if (upper.getY() <= ceiling && netherSafe(level, upper)) return upper;
            var lower = column.atY(preferred - offset);
            if (offset > 0 && lower.getY() > level.getMinY() && netherSafe(level, lower)) return lower;
        }
        return null;
    }

    private static boolean netherSafe(ServerLevel level, BlockPos pos) {
        return QuestShop.safe(level, pos) && !level.getBlockState(pos.below()).is(Blocks.BEDROCK);
    }

    static int surfaceY(BlockPos column, LevelChunk chunk) {
        return chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, column.getX() & 15, column.getZ() & 15) + 1;
    }

    static BlockPos cave(ServerLevel level, BlockPos column, int top) {
        int bottom = Math.max(MIN_CAVE_Y, level.getMinY() + 1);
        for (int height = Math.min(top, level.getMaxY() - 2); height >= bottom; height--) {
            var pos = column.atY(height);
            if (QuestShop.safe(level, pos) && covered(level, pos) && caveSafe(level, pos)) return pos;
        }
        return null;
    }

    private static boolean covered(ServerLevel level, BlockPos pos) {
        for (int n = 2; n <= 9 && pos.getY() + n < level.getMaxY(); n++) {
            var roof = pos.above(n);
            if (level.getBlockState(roof).isSolidRender()) return true;
        }
        return false;
    }

    static boolean caveSafe(ServerLevel level, BlockPos pos) {
        if (pos.getY() < MIN_CAVE_Y || !QuestShop.safe(level, pos)) return false;
        var chunks = level.getChunkSource();
        int xmin = pos.getX() - LAVA_RADIUS, xmax = pos.getX() + LAVA_RADIUS;
        int zmin = pos.getZ() - LAVA_RADIUS, zmax = pos.getZ() + LAVA_RADIUS;
        for (int x = xmin >> 4; x <= xmax >> 4; x++) {
            for (int z = zmin >> 4; z <= zmax >> 4; z++) {
                if (chunks.getChunkNow(x, z) == null) return false;
            }
        }
        var sample = new BlockPos.MutableBlockPos();
        for (int x = xmin; x <= xmax; x++) {
            for (int z = zmin; z <= zmax; z++) {
                for (int y = pos.getY() - LAVA_RADIUS; y <= pos.getY() + LAVA_RADIUS; y++) {
                    if (level.getFluidState(sample.set(x, y, z)).is(FluidTags.LAVA)) return false;
                }
            }
        }
        return true;
    }

    static List<QuestShop.Move> nearbyMoves(List<ServerPlayer> players, int min, int max) {
        var moves = new ArrayList<QuestShop.Move>(players.size());
        for (var player : players) {
            var destination = nearby(player, min, max, moves);
            if (destination == null) return List.of();
            moves.add(new QuestShop.Move(player, destination));
        }
        return moves;
    }

    private static QuestShop.Destination nearby(ServerPlayer player, int min, int max, List<QuestShop.Move> moves) {
        var level = player.level();
        var origin = player.position();
        var random = ThreadLocalRandom.current();
        var dimensions = player.getDimensions(Pose.STANDING);
        for (int attempt = 0; attempt < 48; attempt++) {
            double angle = random.nextDouble(Math.TAU);
            double distance = random.nextDouble() * (max - min) + min;
            double x = origin.x() + Math.cos(angle) * distance;
            double z = origin.z() + Math.sin(angle) * distance;
            var column = BlockPos.containing(x, origin.y(), z);
            if (level.getChunkSource().getChunkNow(column.getX() >> 4, column.getZ() >> 4) == null) continue;
            for (int offset : new int[]{0, 1, -1, 2, -2, 3, -3, 4, -4}) {
                var block = column.offset(0, offset, 0);
                if (!QuestShop.safe(level, block)) continue;
                var destination = new QuestShop.Destination(level, new Vec3(x, block.getY(), z));
                var bounds = dimensions.makeBoundingBox(destination.pos());
                var chunks = level.getChunkSource();
                if (chunks.getChunkNow((int) Math.floor(bounds.minX) >> 4, (int) Math.floor(bounds.minZ) >> 4) == null
                        || chunks.getChunkNow((int) Math.floor(bounds.maxX) >> 4, (int) Math.floor(bounds.maxZ) >> 4) == null) continue;
                if (destination.canArrive(player) && moves.stream().noneMatch(move -> move.destination().level() == level
                        && bounds.intersects(move.player().getDimensions(Pose.STANDING).makeBoundingBox(move.destination().pos())))) {
                    return destination;
                }
            }
        }
        return null;
    }

    static double distanceSquared(Vec3 a, Vec3 b) {
        double x = a.x() - b.x(), z = a.z() - b.z();
        return x * x + z * z;
    }

    private TeleportLanding() {}
}
