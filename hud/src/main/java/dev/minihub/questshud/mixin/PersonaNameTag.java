package dev.minihub.questshud.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.minihub.questshud.PersonaClient;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Name tag above a player's head: "[Титул] name" for players the server sent a tag for. Chat and the tab list arrive decorated from the server. */
@Mixin(EntityRenderer.class)
abstract class PersonaNameTag {
    @ModifyReturnValue(method = "getNameTag", at = @At("RETURN"))
    private Component minihubQuestsHud$title(Component original, Entity entity) {
        return entity instanceof Player player && original != null ? PersonaClient.decorate(player.getUUID(), original) : original;
    }
}
