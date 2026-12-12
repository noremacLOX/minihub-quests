package dev.minihub.quests.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.minihub.quests.QuestEvents;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemInstance;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(Block.class)
abstract class QuestSnowLoot {
    @ModifyReturnValue(method = "getDrops(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/entity/BlockEntity;Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/item/ItemInstance;)Ljava/util/List;", at = @At("RETURN"))
    private static List<ItemStack> minihubQuests$drops(List<ItemStack> original, BlockState state, ServerLevel level,
            BlockPos pos, BlockEntity blockEntity, Entity breaker, ItemInstance tool) {
        return QuestEvents.snowDrops(pos, original);
    }
}
