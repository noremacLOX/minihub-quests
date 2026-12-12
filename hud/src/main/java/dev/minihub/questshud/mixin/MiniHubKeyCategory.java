package dev.minihub.questshud.mixin;

import net.minecraft.ChatFormatting;
import net.minecraft.client.KeyMapping;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(KeyMapping.Category.class)
abstract class MiniHubKeyCategory {
    @Inject(method = "label", at = @At("RETURN"), cancellable = true)
    private void minihub$colorTitle(CallbackInfoReturnable<Component> cir) {
        var category = (KeyMapping.Category) (Object) this;
        if (category.id().equals(Identifier.fromNamespaceAndPath("minihub_quests_hud", "controls"))) {
            cir.setReturnValue(cir.getReturnValue().copy().withStyle(ChatFormatting.RED));
        }
    }
}
