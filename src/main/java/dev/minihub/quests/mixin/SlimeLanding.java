package dev.minihub.quests.mixin;

import dev.minihub.quests.QuestsMod;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.SlimeBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(SlimeBlock.class)
abstract class SlimeLanding {
    @Inject(method = "fallOn", at = @At("HEAD"))
    private void minihubQuests$land(Level level, BlockState state, BlockPos pos, Entity entity,
            double distance, CallbackInfo ci) {
        if (entity instanceof ServerPlayer player) QuestsMod.slimeLanding(player, distance);
    }
}
