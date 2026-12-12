package dev.minihub.quests;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.animal.golem.IronGolem;
import net.minecraft.world.entity.animal.golem.SnowGolem;
import net.minecraft.world.entity.monster.Ghast;
import net.minecraft.world.entity.monster.skeleton.Skeleton;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.hurtingprojectile.LargeFireball;
import net.minecraft.world.entity.vehicle.minecart.AbstractMinecart;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.FlowerPotBlock;
import net.minecraft.world.level.block.state.BlockState;

final class QuestWorld {
    record Site(ServerLevel level, BlockPos pos) {
        Site {
            pos = pos.immutable();
        }
    }

    record FurnaceFuel(Item item, UUID player) {}
    record FurnaceBatch(FurnaceFuel fuel, Item ingredient) {}

    static final Map<Site, UUID> CAMPFIRES = new HashMap<>();
    static final Map<Site, UUID> BELLS = new HashMap<>();
    static final Map<UUID, UUID> GOLEMS = new HashMap<>();
    static final Map<Site, UUID> SNOW = new HashMap<>();
    static final Map<UUID, UUID> SKELETON_TARGETS = new HashMap<>();
    static final Map<UUID, UUID> FIREBALL_GHASTS = new HashMap<>();
    static final Map<UUID, UUID> CARTS = new HashMap<>();
    static final Map<Site, FurnaceFuel> FUEL_INPUTS = new HashMap<>();
    static final Map<Site, FurnaceFuel> BURNING = new HashMap<>();
    static final Map<Site, FurnaceBatch> BATCHES = new HashMap<>();

    private QuestWorld() {}

    static void clear() {
        CAMPFIRES.clear();
        BELLS.clear();
        GOLEMS.clear();
        SNOW.clear();
        SKELETON_TARGETS.clear();
        FIREBALL_GHASTS.clear();
        CARTS.clear();
        FUEL_INPUTS.clear();
        BURNING.clear();
        BATCHES.clear();
    }

    static boolean claimCart(ServerPlayer player, AbstractMinecart cart) {
        UUID owner = CARTS.get(cart.getUUID());
        if (owner == null && player.distanceToSqr(cart) <= 8 * 8) {
            CARTS.put(cart.getUUID(), player.getUUID());
            return true;
        }
        return player.getUUID().equals(owner);
    }

    static void loadEntity(Entity entity, ServerLevel level) {
        if (QuestEvents.use() instanceof QuestEvents.BlockUse use && use.player().level() == level
                && entity.blockPosition().distSqr(use.placedPos()) <= 3 * 3) {
            if (entity instanceof AbstractMinecart && QuestsMod.extraActive(use.player(), Quest.CHICKEN_CART)) {
                CARTS.putIfAbsent(entity.getUUID(), use.player().getUUID());
            }
            if (use.item().is(Items.CARVED_PUMPKIN)
                    && ((entity instanceof SnowGolem && QuestsMod.extraActive(use.player(), Quest.GOLEM_SNOW))
                    || (entity instanceof IronGolem && QuestsMod.extraActive(use.player(), Quest.GOLEM_POPPY)))) {
                GOLEMS.putIfAbsent(entity.getUUID(), use.player().getUUID());
            }
        }
        if (!(entity instanceof Projectile projectile)) return;
        if (QuestsMod.selected(Quest.GHAST_RETURN) && entity instanceof LargeFireball && projectile.getOwner() instanceof Ghast ghast) {
            FIREBALL_GHASTS.putIfAbsent(entity.getUUID(), ghast.getUUID());
        }
        if (QuestsMod.selected(Quest.CROSS_FIRE) && projectile.getOwner() instanceof Skeleton skeleton
                && skeleton.getTarget() instanceof ServerPlayer player && QuestsMod.extraActive(player, Quest.CROSS_FIRE)) {
            SKELETON_TARGETS.putIfAbsent(entity.getUUID(), player.getUUID());
        }
    }

    static boolean flowerAt(BlockState state) {
        return state.is(BlockTags.FLOWERS)
            || state.getBlock() instanceof FlowerPotBlock pot && pot.getPotted().defaultBlockState().is(BlockTags.FLOWERS);
    }

    static void removeBlock(Site site) {
        CAMPFIRES.remove(site);
        BELLS.remove(site);
        SNOW.remove(site);
        FUEL_INPUTS.remove(site);
        BURNING.remove(site);
        BATCHES.remove(site);
    }
}
