package dev.minihub.quests.mixin;

import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import dev.minihub.quests.QuestEvents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.ItemCombinerMenu;
import net.minecraft.world.inventory.MenuType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(AnvilMenu.class)
abstract class QuestAnvil extends ItemCombinerMenu {
    private QuestAnvil(MenuType<?> type, int id, net.minecraft.world.entity.player.Inventory inventory, ContainerLevelAccess access) {
        super(type, id, inventory, access, null);
    }

    @Inject(method = "createResult", at = @At("RETURN"))
    private void minihubQuests$name(CallbackInfo info) {
        if (player instanceof ServerPlayer player) {
            QuestEvents.anvilResult(player, getSlot(0).getItem(), getSlot(2).getItem());
        }
    }
}
