package dev.minihub.quests.mixin;

import dev.minihub.quests.QuestEvents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(DamageSource.class)
abstract class QuestDeathMessage {
    @Inject(method = "getLocalizedDeathMessage", at = @At("HEAD"), cancellable = true)
    private void minihubQuests$deathMessage(LivingEntity victim, CallbackInfoReturnable<Component> callback) {
        var message = QuestEvents.deathMessage((DamageSource) (Object) this, victim);
        if (message != null) callback.setReturnValue(message);
    }
}
