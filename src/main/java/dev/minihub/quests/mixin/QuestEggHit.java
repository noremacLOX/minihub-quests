package dev.minihub.quests.mixin;

import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import dev.minihub.quests.QuestEvents;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownEgg;
import net.minecraft.world.phys.EntityHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ThrownEgg.class)
abstract class QuestEggHit {
    @Inject(method = "onHitEntity", at = @At("HEAD"))
    private void minihubQuests$hit(EntityHitResult hit, CallbackInfo ci) {
        var projectile = (ThrownEgg) (Object) this;
        QuestEvents.eggHit(projectile, projectile.getItem(), hit.getEntity());
    }
}
