package dev.minihub.quests.mixin;

import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import dev.minihub.quests.QuestEvents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.npc.villager.AbstractVillager;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.item.trading.MerchantOffer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(AbstractVillager.class)
abstract class QuestTrade {
    @Inject(method = "notifyTrade", at = @At("HEAD"))
    private void minihubQuests$trade(MerchantOffer offer, CallbackInfo info) {
        if ((Object) this instanceof Villager villager && villager.getTradingPlayer() instanceof ServerPlayer player) {
            QuestEvents.trade(villager, player, offer.getResult());
        }
    }
}
