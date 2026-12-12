package dev.minihub.quests.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.minihub.quests.QuestEvents;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CampfireCookingRecipe;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.level.block.entity.CampfireBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(CampfireBlockEntity.class)
abstract class QuestCampfireCooking {
    @Unique private final UUID[] minihubQuests$cooks = new UUID[4];
    @Unique private final String[] minihubQuests$cookRounds = new String[4];

    @WrapMethod(method = "placeFood")
    private boolean minihubQuests$place(ServerLevel level, LivingEntity user, ItemStack stack, Operation<Boolean> original) {
        if (!QuestEvents.trackCampfires()) return original.call(level, user, stack);
        var fire = (CampfireBlockEntity) (Object) this;
        int slot = -1;
        for (int i = 0; i < fire.getItems().size(); i++) {
            if (fire.getItems().get(i).isEmpty()) { slot = i; break; }
        }
        boolean changed = original.call(level, user, stack);
        if (changed && slot >= 0 && slot < minihubQuests$cooks.length) {
            minihubQuests$cooks[slot] = user == null ? null : user.getUUID();
            minihubQuests$cookRounds[slot] = QuestEvents.roundId();
        }
        return changed;
    }

    @WrapMethod(method = "cookTick")
    private static void minihubQuests$cook(ServerLevel level, BlockPos pos, BlockState state, CampfireBlockEntity fire,
            RecipeManager.CachedCheck<SingleRecipeInput, CampfireCookingRecipe> recipes, Operation<Void> original) {
        if (!QuestEvents.trackCampfires()) {
            original.call(level, pos, state, fire, recipes);
            return;
        }
        var tracking = (QuestCampfireCooking) (Object) fire;
        var cooks = tracking.minihubQuests$cooks;
        var cookRounds = tracking.minihubQuests$cookRounds;
        String round = QuestEvents.roundId();
        Item[] before = new Item[cooks.length];
        for (int i = 0; i < before.length; i++) {
            if (cooks[i] != null && round.equals(cookRounds[i]) && !fire.getItems().get(i).isEmpty()) {
                before[i] = fire.getItems().get(i).getItem();
            }
        }
        original.call(level, pos, state, fire, recipes);
        for (int i = 0; i < before.length; i++) {
            if (before[i] != null && fire.getItems().get(i).isEmpty()) {
                QuestEvents.campfireCooked(fire, before[i], cooks[i]);
                cooks[i] = null;
            }
        }
    }
}
