package dev.minihub.quests.mixin;

import dev.minihub.quests.QuestEvents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Items;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LivingEntity.class)
abstract class QuestMilkSprint {
    @Inject(method = "stopUsingItem", at = @At("HEAD"))
    private void minihubQuests$interrupted(CallbackInfo callback) {
        if ((Object) this instanceof ServerPlayer player && player.getUseItemRemainingTicks() > 0
                && player.getUseItem().is(Items.MILK_BUCKET)) {
            QuestEvents.milkInterrupted(player);
        }
    }
}
