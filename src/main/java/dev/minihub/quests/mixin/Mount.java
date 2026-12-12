package dev.minihub.quests.mixin;

import dev.minihub.quests.QuestsMod;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ServerPlayer.class)
abstract class Mount {
    @Inject(method = "startRiding(Lnet/minecraft/world/entity/Entity;ZZ)Z", at = @At("RETURN"))
    private void minihubQuests$mount(Entity vehicle, boolean force, boolean snap, CallbackInfoReturnable<Boolean> result) {
        if (result.getReturnValue()) QuestsMod.mounted((ServerPlayer) (Object) this, vehicle);
    }
}
