package dev.minihub.quests.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.minihub.quests.QuestEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerPlayerGameMode;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(ServerPlayerGameMode.class)
abstract class QuestPlayerActions {
    @Shadow protected ServerPlayer player;

    @WrapMethod(method = "useItemOn")
    private InteractionResult minihubQuests$use(ServerPlayer player, Level level, ItemStack stack,
            InteractionHand hand, BlockHitResult hit, Operation<InteractionResult> original) {
        return QuestEvents.useOn(player, level, stack, hand, hit, () -> original.call(player, level, stack, hand, hit));
    }

    @WrapMethod(method = "destroyBlock")
    private boolean minihubQuests$break(BlockPos pos, Operation<Boolean> original) {
        return QuestEvents.breakBlock(player, pos, () -> original.call(pos));
    }
}
