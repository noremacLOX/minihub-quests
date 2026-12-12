package dev.minihub.quests.mixin;

import org.spongepowered.asm.mixin.injection.Inject;
import dev.minihub.quests.QuestEvents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemUtils;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ItemUtils.class)
abstract class QuestFillItem {
    @Inject(method = "createFilledResult(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/item/ItemStack;Z)Lnet/minecraft/world/item/ItemStack;", at = @At("HEAD"))
    private static void minihubQuests$filled(ItemStack empty, Player player, ItemStack output, boolean check,
            CallbackInfoReturnable<ItemStack> ci) {
        if (player instanceof ServerPlayer serverPlayer) QuestEvents.filled(serverPlayer, empty, output);
    }
}
