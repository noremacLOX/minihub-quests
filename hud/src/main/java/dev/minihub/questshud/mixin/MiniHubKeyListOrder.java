package dev.minihub.questshud.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import java.util.Arrays;
import java.util.Comparator;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.screens.options.controls.KeyBindsList;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(KeyBindsList.class)
abstract class MiniHubKeyListOrder {
    @WrapOperation(method = "<init>", at = @At(value = "INVOKE", target = "Ljava/util/Arrays;sort([Ljava/lang/Object;)V"))
    private void minihub$moveCategoryFirst(Object[] bindings, Operation<Void> vanilla) {
        vanilla.call((Object) bindings);
        var miniHub = Identifier.fromNamespaceAndPath("minihub_quests_hud", "controls");
        // Stable sort preserves the existing order within MiniHub and among all other bindings.
        Arrays.sort(bindings, Comparator.comparingInt(binding ->
            binding instanceof KeyMapping key && miniHub.equals(key.getCategory().id()) ? 0 : 1));
    }
}
