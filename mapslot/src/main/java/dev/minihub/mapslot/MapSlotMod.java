package dev.minihub.mapslot;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Prediction;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.level.levelgen.Heightmap;

public final class MapSlotMod implements ModInitializer {
    /** The stored map. Saved with the player; copied to the respawned player (dropped first unless keepInventory). */
    public static final AttachmentType<ItemStack> SLOT = AttachmentRegistry.<ItemStack>builder()
        .persistent(ItemStack.CODEC)
        .copyOnDeath()
        .buildAndRegister(Identifier.fromNamespaceAndPath(MapSlotWire.MOD_ID, "map"));

    private static final int SYNC_EVERY = 10;
    private static final int SEARCH_EVERY = 20;
    private static final double SEARCH_RANGE = 96;
    private static final int SEARCH_DEPTH = 64;
    private static final Map<UUID, Tracker> trackers = new HashMap<>();

    @Override
    public void onInitialize() {
        MapSlotWire.register();
        ServerPlayNetworking.registerGlobalReceiver(MapSlotWire.Click.TYPE,
            (payload, context) -> click(context.player(), payload.action()));
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> sync(handler.player, true));
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> trackers.remove(handler.player.getUUID()));
        ServerPlayerEvents.AFTER_RESPAWN.register((oldPlayer, newPlayer, alive) -> sync(newPlayer, true));
        ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
            if (entity instanceof ServerPlayer player) dropOnDeath(player);
        });
        ServerTickEvents.END_SERVER_TICK.register(MapSlotMod::tick);
    }

    public static ItemStack stored(ServerPlayer player) {
        ItemStack stack = player.getAttached(SLOT);
        return stack == null ? ItemStack.EMPTY : stack;
    }

    private static void store(ServerPlayer player, ItemStack stack) {
        if (stack.isEmpty()) player.removeAttached(SLOT);
        else player.setAttached(SLOT, stack);
    }

    private static void click(ServerPlayer player, int action) {
        if (!player.isAlive() || player.isSpectator() || player.containerMenu != player.inventoryMenu) return;
        var menu = player.containerMenu;
        ItemStack stored = stored(player);
        ItemStack carried = menu.getCarried();
        if (action == MapSlotWire.Click.QUICK_MOVE) {
            if (stored.isEmpty()) return;
            ItemStack moving = stored.copy();
            player.getInventory().add(moving);
            store(player, moving);
        } else if (action == MapSlotWire.Click.PUT_OR_TAKE) {
            if (carried.isEmpty()) {
                if (stored.isEmpty()) return;
                menu.setCarried(stored.copy());
                store(player, ItemStack.EMPTY);
            } else if (MapTarget.accepts(carried, player.level())) {
                if (stored.isEmpty()) {
                    store(player, carried.split(1));
                    menu.setCarried(carried);
                } else if (carried.getCount() == 1) {
                    menu.setCarried(stored.copy());
                    store(player, carried.copy());
                } else {
                    return;
                }
            } else {
                return;
            }
        } else {
            return;
        }
        menu.broadcastChanges();
        sync(player, false);
    }

    private static void dropOnDeath(ServerPlayer player) {
        ItemStack stored = stored(player);
        if (stored.isEmpty()) return;
        ServerLevel level = player.level();
        if (level.getGameRules().get(GameRules.KEEP_INVENTORY)) return;
        store(player, ItemStack.EMPTY);
        player.drop(stored.copy(), true, Prediction.SERVER_ONLY);
    }

    private static void tick(MinecraftServer server) {
        int now = server.getTickCount();
        if (now % SYNC_EVERY != 0) return;
        for (ServerPlayer player : server.getPlayerList().getPlayers()) sync(player, false);
    }

    /** Sends the stored map and the found chest when either changed (or always when forced). */
    private static void sync(ServerPlayer player, boolean force) {
        if (!ServerPlayNetworking.canSend(player, MapSlotWire.State.TYPE)) return;
        Tracker tracker = trackers.computeIfAbsent(player.getUUID(), id -> new Tracker());
        ItemStack stored = stored(player);
        BlockPos chest = chest(player, stored, tracker, player.level().getServer().getTickCount());
        if (!force && ItemStack.matches(stored, tracker.sentStack) && Objects.equals(chest, tracker.sentChest)) return;
        tracker.sentStack = stored.copy();
        tracker.sentChest = chest;
        ServerPlayNetworking.send(player, new MapSlotWire.State(stored.copy(), Optional.ofNullable(chest)));
    }

    private static BlockPos chest(ServerPlayer player, ItemStack stored, Tracker tracker, int now) {
        MapTarget target = MapTarget.pick(player, stored);
        if (target == null || !target.treasure()) {
            tracker.searchedX = Double.NaN;
            tracker.chest = null;
            return null;
        }
        double dx = target.x() + .5 - player.getX();
        double dz = target.z() + .5 - player.getZ();
        if (dx * dx + dz * dz > SEARCH_RANGE * SEARCH_RANGE) {
            tracker.chest = null;
            return null;
        }
        boolean sameTarget = target.x() == tracker.searchedX && target.z() == tracker.searchedZ;
        boolean stillThere = tracker.chest != null && player.level().getBlockState(tracker.chest).is(Blocks.CHEST);
        if (sameTarget && (stillThere || now - tracker.searchedAt < SEARCH_EVERY)) {
            if (!stillThere) tracker.chest = null;
            return tracker.chest;
        }
        tracker.searchedX = target.x();
        tracker.searchedZ = target.z();
        tracker.searchedAt = now;
        tracker.chest = findChest(player.level(), (int) Math.floor(target.x()), (int) Math.floor(target.z()));
        return tracker.chest;
    }

    /** Buried treasure: the chest sits in the column under the X, somewhere below the surface. Never loads chunks. */
    static BlockPos findChest(ServerLevel level, int centerX, int centerZ) {
        int[][] order = {{0, 0}, {1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {1, -1}, {-1, 1}, {-1, -1}};
        var pos = new BlockPos.MutableBlockPos();
        for (int[] offset : order) {
            int x = centerX + offset[0];
            int z = centerZ + offset[1];
            if (!level.getChunkSource().hasChunk(x >> 4, z >> 4)) continue;
            int top = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z);
            int bottom = Math.max(level.getMinY(), top - SEARCH_DEPTH);
            for (int y = top; y >= bottom; y--) {
                pos.set(x, y, z);
                if (level.getBlockState(pos).is(Blocks.CHEST)) return pos.immutable();
            }
        }
        return null;
    }

    private static final class Tracker {
        ItemStack sentStack = ItemStack.EMPTY;
        BlockPos sentChest;
        double searchedX = Double.NaN;
        double searchedZ = Double.NaN;
        int searchedAt;
        BlockPos chest;
    }
}
