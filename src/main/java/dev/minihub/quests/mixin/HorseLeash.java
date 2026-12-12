package dev.minihub.quests.mixin;

import dev.minihub.quests.QuestsMod;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Leashable;
import net.minecraft.world.entity.animal.equine.Horse;
import net.minecraft.world.entity.decoration.LeashFenceKnotEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Leashable.class)
interface HorseLeash {
    @Inject(method = "setLeashedTo(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/entity/Entity;Z)V",
        at = @At("HEAD"))
    private static void minihubQuests$tied(Entity entity, Entity holder, boolean sendPacket, CallbackInfo ci) {
        if (entity instanceof Horse horse && holder instanceof LeashFenceKnotEntity knot
                && horse.getLeashHolder() instanceof ServerPlayer player) {
            QuestsMod.tiedHorse(player, horse, knot);
        }
    }
}
