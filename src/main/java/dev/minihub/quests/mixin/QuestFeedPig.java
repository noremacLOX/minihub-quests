package dev.minihub.quests.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.minihub.quests.QuestEvents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.pig.Pig;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(Animal.class)
abstract class QuestFeedPig {
    @WrapMethod(method = "mobInteract")
    private InteractionResult minihubQuests$feed(Player owner, InteractionHand hand, Operation<InteractionResult> original) {
        if (!((Object) this instanceof Pig pig) || !(owner instanceof ServerPlayer player)) return original.call(owner, hand);
        var item = owner.getItemInHand(hand);
        int count = item.is(Items.BEETROOT) ? item.getCount() : -1;
        InteractionResult result = original.call(owner, hand);
        if (count > owner.getItemInHand(hand).getCount()) QuestEvents.pigFed(player, pig);
        return result;
    }
}
