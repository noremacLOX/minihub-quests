package dev.minihub.quests.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.minihub.quests.Titles;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Wraps the call, so whatever Bingo (which cancels getTabListDisplayName at HEAD) or vanilla returned gets the title. */
@Mixin(ClientboundPlayerInfoUpdatePacket.Entry.class)
abstract class QuestTitleTab {
    /** Static: the call sits in the arguments of this(...), where the instance cannot be used yet. */
    @WrapOperation(method = "<init>(Lnet/minecraft/server/level/ServerPlayer;)V",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerPlayer;getTabListDisplayName()Lnet/minecraft/network/chat/Component;"))
    private static Component minihubQuests$tab(ServerPlayer player, Operation<Component> original) {
        return Titles.tabName(player, original.call(player));
    }
}
