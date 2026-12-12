package dev.minihub.quests.mixin;

import dev.minihub.quests.QuestsMod;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ServerPlayer.class)
abstract class SleepStart {
    @Inject(method = "startSleeping", at = @At("RETURN"))
    private void minihubQuests$slept(BlockPos pos, CallbackInfoReturnable<Boolean> result) {
        if (result.getReturnValue()) QuestsMod.slept((ServerPlayer) (Object) this, pos);
    }
}
