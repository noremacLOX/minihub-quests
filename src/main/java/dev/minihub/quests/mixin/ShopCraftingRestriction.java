package dev.minihub.quests.mixin;

import dev.minihub.quests.ShopRestrictions;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.ResultSlot;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(AbstractContainerMenu.class)
abstract class ShopCraftingRestriction {
    @Inject(method = "doClick", at = @At("HEAD"), cancellable = true)
    private void minihub$blockCraftResult(int slotIndex, int button, ContainerInput input, Player player, CallbackInfo callback) {
        var menu = (AbstractContainerMenu) (Object) this;
        if (player instanceof ServerPlayer serverPlayer && slotIndex >= 0 && slotIndex < menu.slots.size()
                && menu.getSlot(slotIndex) instanceof ResultSlot && ShopRestrictions.denyCrafting(serverPlayer)) {
            callback.cancel();
        }
    }
}
