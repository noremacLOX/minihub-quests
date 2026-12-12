package dev.minihub.quests;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;

final class ScatterSearch {
    private static final int DIRECTIONS = 24;
    private static final int GATHER_MIN = 1000;
    private static final double ANGLE_STEP = Math.PI * (3 - Math.sqrt(5));
    private static final TicketType SEARCH_TICKET = new TicketType(1201, TicketType.PLAYER_LOADING.flags());

    private final MinecraftServer server;
    private final List<ServerPlayer> players;
    private final List<Origin> origins;
    private final ShopService service;
    private final BiConsumer<ScatterSearch, List<QuestShop.Move>> completion;
    private final long min;
    private final long max;
    private final boolean strictGather;
    private final List<Vec3> exactGatherPoints;
    private final boolean useExactGatherPoints;
    private final Set<ChunkTicket> tickets = new HashSet<>();
    private final List<QuestShop.Move> moves = new ArrayList<>();
    private final CompletableFuture<List<QuestShop.Move>> result = new CompletableFuture<>();

    ScatterSearch(ServerPlayer anchor, List<ServerPlayer> players, ShopService service,
            BiConsumer<ScatterSearch, List<QuestShop.Move>> completion) {
        this(anchor, players, service, service == ShopService.SCATTER_SHORT ? 200 : service == ShopService.GATHER ? GATHER_MIN : 2000,
            service == ShopService.SCATTER_SHORT ? 500 : 10_000, true, false, completion);
    }

    ScatterSearch(ServerPlayer anchor, List<ServerPlayer> players, ShopService service, long min, long max,
            boolean allowCave, boolean strictGather, BiConsumer<ScatterSearch, List<QuestShop.Move>> completion) {
        server = anchor.level().getServer();
        this.players = players;
        this.service = service;
        this.completion = completion;
        this.min = min;
        this.max = max;
        this.strictGather = strictGather;
        Vec3 anchorPos = anchor.position();
        var other = players.stream().map(ServerPlayer::position)
            .filter(pos -> TeleportLanding.distanceSquared(pos, anchorPos) > 1e-12).findFirst().orElse(null);
        useExactGatherPoints = strictGather && service == ShopService.GATHER && min == max && other != null;
        exactGatherPoints = useExactGatherPoints ? circleIntersections(anchorPos, other, min) : List.of();
        origins = service == ShopService.GATHER
            ? List.of(origin(anchor, server.overworld(), anchor.position(), allowCave))
            : players.stream().map(player -> origin(player, player.level(), player.position(), allowCave)).toList();
    }

    private static Origin origin(ServerPlayer player, ServerLevel level, Vec3 pos, boolean allowCave) {
        return new Origin(player, level, pos, player.getRandom().nextDouble() * Math.TAU,
            allowCave && TeleportLanding.rollCave(player.getRandom()));
    }

    void start() { start(45_000); }

    void start(long timeoutMillis) {
        result.orTimeout(timeoutMillis, TimeUnit.MILLISECONDS).whenCompleteAsync((found, failure) -> {
            try {
                completion.accept(this, failure == null && stillSafe(found) ? found : List.of());
            } finally {
                tickets.forEach(ScatterSearch::release);
                tickets.clear();
            }
        }, server);
        search(0, 0);
    }

    void cancel() { result.cancel(false); }

    private void search(int playerIndex, int direction) {
        if (result.isDone()) return;
        if (playerIndex == origins.size()) {
            result.complete(List.copyOf(moves));
            return;
        }
        var origin = origins.get(playerIndex);
        int attempts = useExactGatherPoints ? exactGatherPoints.size() : DIRECTIONS;
        if (direction >= attempts || service != ShopService.GATHER && origin.player.level() != origin.level) {
            result.complete(List.of());
            return;
        }
        var border = origin.level.getWorldBorder();
        double farX = Math.max(Math.abs(border.getMinX() - origin.pos.x()), Math.abs(border.getMaxX() - origin.pos.x()));
        double farZ = Math.max(Math.abs(border.getMinZ() - origin.pos.z()), Math.abs(border.getMaxZ() - origin.pos.z()));
        double reachable = Math.min(max, Math.hypot(farX, farZ));
        if (min > reachable) {
            result.complete(List.of());
            return;
        }
        double distance = min + origin.player.getRandom().nextDouble() * (reachable - min);
        double angle = origin.angle + direction * ANGLE_STEP;
        var xz = useExactGatherPoints ? exactGatherPoints.get(direction)
            : new Vec3(origin.pos.x() + distance * Math.cos(angle), origin.pos.y(), origin.pos.z() + distance * Math.sin(angle));
        var column = BlockPos.containing(xz);
        if (origin.level.getWorldBorder().getDistanceToBorder(xz.x(), xz.z()) < .5
                || service == ShopService.GATHER && !farFromPlayers(origin.level, xz)
                || moves.stream().anyMatch(move -> move.destination().level() == origin.level
                    && TeleportLanding.distanceSquared(move.destination().pos(), xz) < 64)) {
            search(playerIndex, direction + 1);
            return;
        }
        ChunkPos pos = new ChunkPos(column.getX() >> 4, column.getZ() >> 4);
        var ticket = new ChunkTicket(origin.level, pos, origin.cave ? 1 : 0);
        boolean added = tickets.add(ticket);
        var cache = origin.level.getChunkSource();
        var loaded = added ? cache.addTicketAndLoadWithRadius(SEARCH_TICKET, pos, ticket.radius)
            : CompletableFuture.completedFuture(null);
        loaded.whenCompleteAsync((unused, failure) -> {
            if (result.isDone()) return;
            var chunk = failure == null ? cache.getChunkNow(pos.x(), pos.z()) : null;
            if (chunk != null) {
                int caveCeiling = origin.level.dimensionType().hasCeiling() ? column.getY() - 3
                    : TeleportLanding.surfaceY(column, chunk) - 4;
                var cave = origin.cave ? TeleportLanding.cave(origin.level, column, caveCeiling) : null;
                var landing = cave == null ? TeleportLanding.ordinary(origin.level, column, chunk) : cave;
                if (landing != null) {
                    var target = new QuestShop.Destination(origin.level, new Vec3(xz.x(), landing.getY(), xz.z()), cave != null);
                    if (service == ShopService.GATHER) {
                        for (var player : players) moves.add(new QuestShop.Move(player, target));
                    } else moves.add(new QuestShop.Move(origin.player, target));
                    search(playerIndex + 1, 0);
                    return;
                }
            }
            if (added && tickets.remove(ticket)) release(ticket);
            search(playerIndex, direction + 1);
        }, server);
    }

    boolean stillSafe(List<QuestShop.Move> found) {
        if (found.isEmpty()) return false;
        if (service == ShopService.GATHER && !farFromPlayers(found.getFirst().destination().level(), found.getFirst().destination().pos())) {
            return false;
        }
        for (var move : found) {
            var destination = move.destination();
            if (server.getLevel(destination.level().dimension()) != destination.level()) return false;
            var landing = BlockPos.containing(destination.pos());
            int margin = destination.underground() ? 5 : 1;
            for (int x = (landing.getX() - margin) >> 4; x <= (landing.getX() + margin) >> 4; x++) {
                for (int z = (landing.getZ() - margin) >> 4; z <= (landing.getZ() + margin) >> 4; z++) {
                    destination.level().getChunk(x, z);
                }
            }
            if (!QuestShop.safe(destination.level(), landing) || !destination.canArrive(move.player())) {
                return false;
            }
            if (service != ShopService.GATHER) {
                if (move.player().level() != destination.level()) return false;
                if (!inRange(move.player().position(), destination.pos())) return false;
            }
        }
        return true;
    }

    private boolean farFromPlayers(ServerLevel destination, Vec3 point) {
        if (strictGather) return players.stream().allMatch(player -> inRange(player.position(), point));
        for (var player : server.getPlayerList().getPlayers()) {
            if (player.level() != destination && !players.contains(player)) continue;
            var position = player.position();
            if (TeleportLanding.distanceSquared(position, point) < GATHER_MIN * GATHER_MIN) return false;
        }
        return true;
    }

    private static List<Vec3> circleIntersections(Vec3 a, Vec3 b, double radius) {
        double dx = b.x() - a.x();
        double dz = b.z() - a.z();
        double distance = Math.hypot(dx, dz);
        if (distance > 2 * radius) return List.of();
        double height = Math.sqrt(Math.max(0, radius * radius - distance * distance / 4));
        double x = (a.x() + b.x()) / 2;
        double z = (a.z() + b.z()) / 2;
        double offsetX = -dz / distance * height;
        double offsetZ = dx / distance * height;
        var first = new Vec3(x + offsetX, a.y(), z + offsetZ);
        if (height == 0) return List.of(first);
        var second = new Vec3(x - offsetX, a.y(), z - offsetZ);
        return java.util.concurrent.ThreadLocalRandom.current().nextBoolean() ? List.of(first, second) : List.of(second, first);
    }

    private boolean inRange(Vec3 from, Vec3 to) {
        // Exact-distance requests can differ by a few floating-point units after translation.
        double distance = Math.sqrt(TeleportLanding.distanceSquared(from, to));
        return distance >= min - 1e-6 && distance <= max + 1e-6;
    }

    private static void release(ChunkTicket ticket) {
        ticket.level.getChunkSource().removeTicketWithRadius(SEARCH_TICKET, ticket.pos, ticket.radius);
    }

    private record Origin(ServerPlayer player, ServerLevel level, Vec3 pos, double angle, boolean cave) {}
    private record ChunkTicket(ServerLevel level, ChunkPos pos, int radius) {}
}
