package dev.minihub.quests.mixin;

import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import dev.minihub.quests.QuestEvents;
import java.util.Collection;
import net.minecraft.advancements.triggers.FishingRodHookedTrigger;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.projectile.FishingHook;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(FishingRodHookedTrigger.class)
abstract class QuestFishCatch {
    @Inject(method = "trigger(Lnet/minecraft/server/level/ServerPlayer;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/entity/projectile/FishingHook;Ljava/util/Collection;)V", at = @At("HEAD"))
    private void minihubQuests$catch(ServerPlayer player, ItemStack rod, FishingHook hook, Collection<ItemStack> loot,
            CallbackInfo ci) {
        QuestEvents.fishing(player, hook, loot);
    }
}
