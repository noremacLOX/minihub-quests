package dev.minihub.quests.mixin;

import dev.minihub.quests.QuestEvents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LivingEntity.class)
abstract class QuestPoison {
    @Inject(method = "addEffect(Lnet/minecraft/world/effect/MobEffectInstance;Lnet/minecraft/world/entity/Entity;)Z", at = @At("RETURN"))
    private void minihubQuests$poison(MobEffectInstance effect, Entity source, CallbackInfoReturnable<Boolean> result) {
        if (result.getReturnValue() && effect.is(MobEffects.POISON) && (Object) this instanceof ServerPlayer player) {
            var applied = player.getEffect(MobEffects.POISON);
            if (applied != null) QuestEvents.poisonChanged(player, applied, source);
        }
    }
}
