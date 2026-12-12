package dev.minihub.quests.mixin;

import dev.minihub.quests.QuestsMod;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stat;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerPlayer.class)
abstract class BingoStatistics {
    @Inject(method = "awardStat", at = @At("TAIL"))
    private void minihub$recordMatchStat(Stat<?> stat, int amount, CallbackInfo ci) {
        QuestsMod.recordBingoStat((ServerPlayer) (Object) this, stat, amount);
    }
}