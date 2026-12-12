package dev.minihub.quests.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.minihub.quests.QuestEvents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.BoneMealItem;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.SaplingBlock;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(BoneMealItem.class)
abstract class QuestBoneMeal {
    @WrapMethod(method = "useOn")
    private InteractionResult minihubQuests$grow(UseOnContext context, Operation<InteractionResult> original) {
        var pos = context.getClickedPos();
        var level = context.getLevel();
        if (!(context.getPlayer() instanceof ServerPlayer player) || pos.getY() <= 200
                || !(level.getBlockState(pos).getBlock() instanceof SaplingBlock)) {
            return original.call(context);
        }
        var result = original.call(context);
        if (result.consumesAction() && !(level.getBlockState(pos).getBlock() instanceof SaplingBlock)) {
            QuestEvents.grewTree(player);
        }
        return result;
    }
}
