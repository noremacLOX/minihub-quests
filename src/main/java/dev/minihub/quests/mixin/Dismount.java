package dev.minihub.quests.mixin;

import dev.minihub.quests.QuestsMod;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Entity.class)
abstract class Dismount {
    @Inject(method = "removeVehicle", at = @At("HEAD"))
    private void minihubQuests$dismount(CallbackInfo ci) {
        if ((Object) this instanceof ServerPlayer player) QuestsMod.clearTrip(player);
    }
}
