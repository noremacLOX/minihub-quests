package dev.minihub.quests;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.monster.Witch;
import net.minecraft.world.phys.Vec3;

final class WitchAmbush {
    private static final String TAG = "minihub_quests_sabotage_witch";
    private static final Set<UUID> active = new HashSet<>();
    private static final Set<UUID> eventWitches = new HashSet<>();
    private static final Set<Witch> loaded = new HashSet<>();
    private static final double[] BACK_OFFSETS = {2.5, 3.5, 4.5};
    private static final int[] SIDE_OFFSETS = {0, 1, -1, 2, -2};
    private static final int[] Y_OFFSETS = {0, 1, -1, 2, -2};

    static void register() {
        ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> {
            if (entity instanceof Witch witch && witch.entityTags().contains(TAG)) loaded.add(witch);
        });
        ServerEntityEvents.ENTITY_UNLOAD.register((entity, level) -> {
            if (entity instanceof Witch witch) loaded.remove(witch);
        });
    }

    static boolean spawn(Witch witch) { return spawn(witch, active); }

    private static boolean spawn(Witch witch, Set<UUID> owner) {
        witch.addTag(TAG);
        owner.add(witch.getUUID());
        boolean spawned = false;
        try {
            spawned = ((ServerLevel) witch.level()).addFreshEntity(witch);
            return spawned;
        } finally {
            if (!spawned) owner.remove(witch.getUUID());
        }
    }

    static void discard(Witch witch) {
        active.remove(witch.getUUID());
        eventWitches.remove(witch.getUUID());
        loaded.remove(witch);
        witch.discard();
    }

    static void discardExpired() {
        // Unloaded ambush witches keep their tag and are removed when their chunk loads again.
        for (var witch : loaded.stream().filter(witch -> !active.contains(witch.getUUID()) && !eventWitches.contains(witch.getUUID())).toList()) {
            discard(witch);
        }
    }

    static void reset() {
        active.clear();
        discardExpired();
    }

    static List<Witch> prepareAll(List<ServerPlayer> players, int countPerPlayer) {
        var witches = new ArrayList<Witch>();
        for (var player : players) {
            for (int i = 0; i < countPerPlayer; i++) {
                var witch = prepare(player, witches);
                if (witch == null) return List.of();
                witches.add(witch);
            }
        }
        return witches;
    }

    static boolean startEvent(List<ServerPlayer> players, int countPerPlayer) {
        var witches = prepareAll(players, countPerPlayer);
        if (witches.isEmpty()) return false;
        try {
            for (var witch : witches) {
                if (spawn(witch, eventWitches)) continue;
                finishEvent();
                return false;
            }
            return !witches.isEmpty();
        } catch (RuntimeException failure) {
            QuestsMod.LOG.error("Could not spawn event witches", failure);
            finishEvent();
            return false;
        }
    }

    static void finishEvent() {
        if (eventWitches.isEmpty()) return;
        eventWitches.clear();
        discardExpired();
    }

    private static Witch prepare(ServerPlayer player, List<Witch> reserved) {
        var level = player.level();
        if (level.getDifficulty() == Difficulty.PEACEFUL) return null;
        double yaw = Math.toRadians(player.getYRot());
        double backX = Math.sin(yaw), backZ = -Math.cos(yaw);
        var origin = player.position();
        var witch = EntityTypes.WITCH.create(level, EntitySpawnReason.TRIGGERED);
        if (witch == null) return null;
        for (double distance : BACK_OFFSETS) {
            for (int side : SIDE_OFFSETS) {
                var column = BlockPos.containing(origin.x() + distance * backX + side * backZ, origin.y(),
                    origin.z() + distance * backZ - side * backX);
                for (int dy : Y_OFFSETS) {
                    var pos = column.offset(0, dy, 0);
                    if (!QuestShop.safe(level, pos)) continue;
                    var center = Vec3.atBottomCenterOf(pos);
                    witch.snapTo(center, player.getYRot(), 0);
                    if (!level.noCollision(witch) || reserved.stream().anyMatch(other -> other.level() == level
                            && other.getBoundingBox().intersects(witch.getBoundingBox()))) continue;
                    witch.setTarget(player);
                    return witch;
                }
            }
        }
        return null;
    }

    private WitchAmbush() {}
}
