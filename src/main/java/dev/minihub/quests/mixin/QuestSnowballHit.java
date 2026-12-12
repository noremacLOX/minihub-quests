package dev.minihub.quests.mixin;

import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import dev.minihub.quests.QuestEvents;
import net.minecraft.world.entity.projectile.throwableitemprojectile.Snowball;
import net.minecraft.world.phys.EntityHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(Snowball.class)
abstract class QuestSnowballHit {
    @Inject(method = "onHitEntity", at = @At("HEAD"))
    private void minihubQuests$hit(EntityHitResult hit, CallbackInfo ci) {
        var projectile = (Snowball) (Object) this;
        QuestEvents.snowballHit(projectile, projectile.getItem(), hit.getEntity());
    }
}
