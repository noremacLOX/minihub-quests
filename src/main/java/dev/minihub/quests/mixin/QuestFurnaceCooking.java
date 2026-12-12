package dev.minihub.quests.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.minihub.quests.QuestEvents;
import dev.minihub.quests.ShopRestrictions;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(AbstractFurnaceBlockEntity.class)
abstract class QuestFurnaceCooking {
    @Shadow private int litTimeRemaining;
    @Shadow private int cookingTimer;

    @WrapMethod(method = "serverTick")
    private static void minihubQuests$cook(ServerLevel level, BlockPos pos, BlockState state,
            AbstractFurnaceBlockEntity furnace, Operation<Void> original) {
        if (ShopRestrictions.furnacePaused(level)) return;
        if (!state.is(Blocks.FURNACE) || !QuestEvents.trackFurnaces()) {
            original.call(level, pos, state, furnace);
            return;
        }
        var accessor = (QuestFurnaceCooking) (Object) furnace;
        var ingredient = furnace.getItem(0).copy();
        var fuel = furnace.getItem(1).getItem();
        int fire = accessor.litTimeRemaining;
        int progress = accessor.cookingTimer;
        int output = furnace.getItem(2).getCount();
        original.call(level, pos, state, furnace);
        QuestEvents.furnaceTick(furnace, level, pos, ingredient, fuel, fire, accessor.litTimeRemaining,
            progress, accessor.cookingTimer, furnace.getItem(2).getCount() > output);
    }
}
