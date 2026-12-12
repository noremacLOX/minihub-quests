package dev.minihub.quests;

import dev.minihub.questwire.TeammatePositions;
import java.util.Comparator;
import java.util.Objects;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

final class TeammateMarkers {
    static void push(MinecraftServer server, ServerPlayer player, QuestsMod.Session session) {
        if (!ServerPlayNetworking.canSend(player, TeammatePositions.TYPE)) return;
        var next = snapshot(server, player);
        if (!next.equals(session.teammatePositions)) {
            ServerPlayNetworking.send(player, next);
            session.teammatePositions = next;
        }
    }

    private static TeammatePositions snapshot(MinecraftServer server, ServerPlayer player) {
        if (!player.isAlive() || !QuestsMod.canProgress(player)) return TeammatePositions.EMPTY;
        var team = QuestsMod.ROUNDS.team(player.getUUID());
        if (team == null) return TeammatePositions.EMPTY;
        var players = server.getPlayerList();
        var dimension = player.level().dimension();
        var markers = team.members().stream().distinct()
            .filter(id -> !id.equals(player.getUUID()))
            .map(players::getPlayer)
            .filter(Objects::nonNull)
            .filter(ally -> ally.isAlive() && ally.level().dimension().equals(dimension) && QuestsMod.canProgress(ally))
            .sorted(Comparator.comparingDouble(player::distanceToSqr))
            .limit(TeammatePositions.LIMIT)
            .map(ally -> new TeammatePositions.Marker(ally.getUUID(), ally.getGameProfile().name(),
                ally.position()))
            .toList();
        return markers.isEmpty() ? TeammatePositions.EMPTY : new TeammatePositions(dimension.identifier(), markers);
    }

    private TeammateMarkers() {}
}
