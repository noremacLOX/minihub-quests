package dev.minihub.quests.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.minihub.quests.QuestEvents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ItemLike;
import net.minecraft.world.level.block.BeehiveBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(BeehiveBlock.class)
abstract class QuestBottledHoney {
    @WrapOperation(method = "useItemOn", at = @At(value = "NEW",
        target = "(Lnet/minecraft/world/level/ItemLike;)Lnet/minecraft/world/item/ItemStack;"))
    private ItemStack minihubQuests$trackHoney(ItemLike item, Operation<ItemStack> original) {
        ItemStack stack = original.call(item);
        QuestEvents.bottledHoney(stack);
        return stack;
    }
}
