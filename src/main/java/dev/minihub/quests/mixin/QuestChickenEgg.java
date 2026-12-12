package dev.minihub.quests.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.minihub.quests.QuestEvents;
import java.util.function.BiConsumer;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.animal.chicken.Chicken;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.loot.LootTable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(Chicken.class)
abstract class QuestChickenEgg {
    @WrapOperation(method = "aiStep", at = @At(value = "INVOKE", target =
        "Lnet/minecraft/world/entity/animal/chicken/Chicken;dropFromGiftLootTable(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/resources/ResourceKey;Ljava/util/function/BiConsumer;)Z"))
    private boolean minihubQuests$egg(Chicken chicken, ServerLevel level, ResourceKey<LootTable> loot,
            BiConsumer<ServerLevel, ItemStack> drop, Operation<Boolean> original) {
        BiConsumer<ServerLevel, ItemStack> tagged = (world, egg) -> drop.accept(world, QuestEvents.laidEgg(egg));
        return original.call(chicken, level, loot, tagged);
    }
}
