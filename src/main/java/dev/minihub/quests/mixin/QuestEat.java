package dev.minihub.quests.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.minihub.quests.QuestEvents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.Consumable;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(Consumable.class)
abstract class QuestEat {
    @WrapMethod(method = "onConsume")
    private ItemStack minihubQuests$consume(Level level, LivingEntity entity, ItemStack input, Operation<ItemStack> original) {
        return entity instanceof ServerPlayer player ? QuestEvents.consume(player, input, () -> original.call(level, entity, input))
            : original.call(level, entity, input);
    }
}
