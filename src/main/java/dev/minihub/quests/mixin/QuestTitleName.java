package dev.minihub.quests.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.minihub.quests.Titles;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(Player.class)
abstract class QuestTitleName {
    @ModifyReturnValue(method = "getDisplayName", at = @At("RETURN"))
    private Component minihubQuests$title(Component original) {
        return (Object) this instanceof ServerPlayer player ? Titles.displayName(player.getUUID(), original) : original;
    }
}
