package dev.minihub.quests.mixin;

import dev.minihub.quests.QuestEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.CakeBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(CakeBlock.class)
abstract class QuestCake {
    @Inject(method = "eat", at = @At("RETURN"))
    private static void minihubQuests$cake(LevelAccessor level, BlockPos pos, BlockState state, Player owner,
            CallbackInfoReturnable<InteractionResult> result) {
        if (result.getReturnValue().consumesAction() && owner instanceof ServerPlayer player) QuestEvents.cakeEaten(player);
    }
}
