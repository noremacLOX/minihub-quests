package dev.minihub.quests.mixin;

import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import dev.minihub.quests.QuestEvents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ServerPlayer.class)
abstract class QuestDeaths {
    @Inject(method = "die", at = @At("HEAD"))
    private void minihubQuests$death(DamageSource source, CallbackInfo info) {
        QuestEvents.playerDied((ServerPlayer) (Object) this, source);
    }
}
