package dev.minihub.quests.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.minihub.quests.QuestEvents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.AbstractFurnaceMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(AbstractContainerMenu.class)
abstract class QuestFurnacePlayer {
    @WrapMethod(method = "clicked")
    private void minihubQuests$click(int slot, int button, ContainerInput input, Player owner, Operation<Void> original) {
        if (!((Object) this instanceof AbstractFurnaceMenu menu) || !(owner instanceof ServerPlayer player)
                || !(menu.getSlot(1).container instanceof AbstractFurnaceBlockEntity furnace)) {
            original.call(slot, button, input, owner);
            return;
        }
        var before = furnace.getItem(1).copy();
        original.call(slot, button, input, owner);
        QuestEvents.furnaceInput(player, furnace, before, furnace.getItem(1));
    }
}
