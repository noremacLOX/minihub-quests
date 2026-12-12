package dev.minihub.quests.engine;

import dev.minihub.quests.EngineBridge;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CompletableFuture;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * Finds one safe surface spot per team on a ring around the match centre. Chunks load asynchronously, at most a few
 * requests per tick, so the server never freezes. The chunks of the found spots stay loaded until {@link #release}.
 */
final class SpawnSearch {
    /** Expires on its own after two minutes, so a forgotten ticket cannot keep chunks forever. */
    private static final TicketType TICKET = new TicketType(2400, TicketType.PLAYER_LOADING.flags());
    private static final int MAX_CHUNKS = 25, RETARGETS = 6, REQUESTS_PER_TICK = 2, TIMEOUT_TICKS = 20 * 60, HOLD_RADIUS = 2;
    private static final double TURN = 0.2;

    private final ServerLevel level;
    private final List<Slot> slots = new ArrayList<>();
    private final List<ChunkPos> held = new ArrayList<>();
    private int ticks;
    private boolean failed;

    private static final class Slot {
        final double angle;
        int tries;
        BlockPos target;
        List<ChunkPos> candidates;
        int next;
        ChunkPos pending;
        CompletableFuture<?> loading;
        BlockPos found;

        Slot(double angle) { this.angle = angle; }
    }

    private final BlockPos centre;
    private final int radius;

    SpawnSearch(ServerLevel level, BlockPos centre, int radius, int teams, Random random) {
        this.level = level;
        this.centre = centre;
        this.radius = radius;
        double rotation = random.nextDouble() * Math.TAU;
        for (int i = 0; i < teams; i++) {
            var slot = new Slot(rotation + i * Math.TAU / teams);
            aim(slot);
            slots.add(slot);
        }
    }

    /** Points the slot at its ring position; later tries turn it a little to either side (water, mountains). */
    private void aim(Slot slot) {
        double turn = slot.tries == 0 ? 0 : (slot.tries % 2 == 0 ? -1 : 1) * ((slot.tries + 1) / 2) * TURN;
        double angle = slot.angle + turn;
        slot.target = BlockPos.containing(centre.getX() + Math.cos(angle) * radius, 64, centre.getZ() + Math.sin(angle) * radius);
        int cx = slot.target.getX() >> 4, cz = slot.target.getZ() >> 4;
        var candidates = new ArrayList<ChunkPos>();
        for (int dx = -3; dx <= 3; dx++) for (int dz = -3; dz <= 3; dz++) candidates.add(new ChunkPos(cx + dx, cz + dz));
        candidates.sort(Comparator.comparingInt(pos -> (pos.x() - cx) * (pos.x() - cx) + (pos.z() - cz) * (pos.z() - cz)));
        // Every second chunk of the ring: neighbours rarely differ, so this halves the loading.
        slot.candidates = candidates.stream().filter(pos -> ((pos.x() + pos.z()) & 1) == 0 || pos.x() == cx && pos.z() == cz)
            .limit(MAX_CHUNKS).toList();
        slot.next = 0;
    }

    /** Advances the search; returns true when it is finished (see {@link #failed} and {@link #spots}). */
    boolean tick() {
        if (done()) return true;
        if (++ticks > TIMEOUT_TICKS) {
            failed = true;
            return true;
        }
        var cache = level.getChunkSource();
        int requests = 0;
        for (Slot slot : slots) {
            if (slot.found != null) continue;
            if (slot.pending != null) {
                if (!slot.loading.isDone()) continue;
                LevelChunk chunk = cache.getChunkNow(slot.pending.x(), slot.pending.z());
                BlockPos spot = chunk == null ? null : bestSpot(chunk, slot.target);
                if (spot != null) {
                    slot.found = spot;
                    cache.addTicketWithRadius(TICKET, slot.pending, HOLD_RADIUS);
                    held.add(slot.pending);
                }
                cache.removeTicketWithRadius(TICKET, slot.pending, 0);
                slot.pending = null;
                slot.loading = null;
                if (spot != null) continue;
            }
            if (slot.next >= slot.candidates.size()) {
                if (++slot.tries > RETARGETS) {
                    failed = true;
                    return true;
                }
                aim(slot);
            }
            if (requests >= REQUESTS_PER_TICK) continue;
            slot.pending = slot.candidates.get(slot.next++);
            slot.loading = cache.addTicketAndLoadWithRadius(TICKET, slot.pending, 0);
            requests++;
        }
        return done();
    }

    private boolean done() {
        return failed || slots.stream().allMatch(slot -> slot.found != null);
    }

    boolean failed() { return failed; }

    /** One spot per team (feet position), in team order. */
    List<BlockPos> spots() { return slots.stream().map(slot -> slot.found).toList(); }

    private BlockPos bestSpot(LevelChunk chunk, BlockPos target) {
        BlockPos best = null;
        long bestDistance = Long.MAX_VALUE;
        var pos = chunk.getPos();
        for (int lx = 2; lx < 16; lx += 4) {
            for (int lz = 2; lz < 16; lz += 4) {
                int x = pos.getMinBlockX() + lx, z = pos.getMinBlockZ() + lz;
                int y = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, lx, lz) + 1;
                var feet = new BlockPos(x, y, z);
                if (y <= level.getSeaLevel() - 8 || !EngineBridge.safe(level, feet)) continue;
                var floor = level.getBlockState(feet.below());
                if (floor.is(BlockTags.LEAVES) || floor.is(BlockTags.ICE)) continue;
                long dx = x - target.getX(), dz = z - target.getZ(), distance = dx * dx + dz * dz;
                if (distance < bestDistance) {
                    bestDistance = distance;
                    best = feet;
                }
            }
        }
        return best;
    }

    /** Drops every ticket of this search (pending loads and held spots). */
    void release() {
        var cache = level.getChunkSource();
        for (Slot slot : slots) {
            if (slot.pending != null) cache.removeTicketWithRadius(TICKET, slot.pending, 0);
            slot.pending = null;
        }
        for (ChunkPos pos : held) cache.removeTicketWithRadius(TICKET, pos, HOLD_RADIUS);
        held.clear();
    }
}
