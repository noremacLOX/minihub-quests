package dev.minihub.quests.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.minihub.quests.QuestEvents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ItemEntity.class)
abstract class QuestItemPickup {
    @WrapOperation(method = "playerTouch", at = @At(value = "INVOKE", target =
        "Lnet/minecraft/world/entity/player/Inventory;add(Lnet/minecraft/world/item/ItemStack;)Z"))
    private boolean minihubQuests$pick(Inventory inventory, ItemStack stack, Operation<Boolean> original, Player owner) {
        return owner instanceof ServerPlayer player
            ? QuestEvents.pickup(player, stack, () -> original.call(inventory, stack))
            : original.call(inventory, stack);
    }
}
