package dev.minihub.quests;

import dev.minihub.questwire.JournalState;
import dev.minihub.questwire.ScanPoints;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/** Saves coordinates bought in the SCAN shop section and shares them with the buyer's Bingo team for this match. */
final class ScanMarkers {
    private static final Map<String, List<ScanPoints.Point>> GROUPS = new HashMap<>();
    private static final Map<UUID, ScanPoints> SENT = new HashMap<>();
    private static String round = "";
    private static int nextId = 1;

    static void register() {
        ScanPoints.register();
        ServerPlayNetworking.registerGlobalReceiver(ScanPoints.Remove.TYPE,
            (payload, context) -> remove(context.player(), payload.id()));
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> SENT.remove(handler.player.getUUID()));
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> SENT.remove(handler.player.getUUID()));
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (syncRound() || server.getTickCount() % 10 == 0) push(server);
        });
    }

    /** Called by QuestShop after a successful SCAN purchase. */
    static void add(ServerPlayer buyer, JournalState.Target target, BlockPos found, boolean hasY) {
        syncRound();
        var points = GROUPS.computeIfAbsent(group(buyer.getUUID()), key -> new ArrayList<>());
        points.add(new ScanPoints.Point(nextId++, target.offer(), target.id(), target.title(),
            buyer.level().dimension().identifier(), found.getX(), hasY ? found.getY() : 0, found.getZ(), hasY,
            buyer.getGameProfile().name()));
        while (points.size() > ScanPoints.LIMIT) points.removeFirst();
    }

    private static void remove(ServerPlayer player, int id) {
        var points = GROUPS.get(group(player.getUUID()));
        if (points != null) points.removeIf(point -> point.id() == id);
    }

    private static boolean syncRound() {
        String current = QuestsMod.ROUNDS.current().id();
        if (current.equals(round)) return false;
        round = current;
        GROUPS.clear();
        return true;
    }

    private static String group(UUID player) {
        var team = QuestsMod.ROUNDS.team(player);
        return team == null ? "player:" + player : "team:" + team.id();
    }

    private static void push(MinecraftServer server) {
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (!ServerPlayNetworking.canSend(player, ScanPoints.TYPE)) continue;
            var points = GROUPS.getOrDefault(group(player.getUUID()), List.of());
            var next = points.isEmpty() ? ScanPoints.EMPTY : new ScanPoints(round, List.copyOf(points));
            if (!next.equals(SENT.get(player.getUUID()))) {
                ServerPlayNetworking.send(player, next);
                SENT.put(player.getUUID(), next);
            }
        }
    }

    private ScanMarkers() {}
}
