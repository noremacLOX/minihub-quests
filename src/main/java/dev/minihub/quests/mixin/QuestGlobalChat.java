package dev.minihub.quests.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.brigadier.context.CommandContext;
import dev.minihub.quests.QuestEvents;
import java.util.function.Consumer;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.arguments.MessageArgument;
import net.minecraft.network.chat.PlayerChatMessage;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(MessageArgument.class)
abstract class QuestGlobalChat {
    @WrapMethod(method = "resolveChatMessage")
    private static void minihubQuests$global(CommandContext<CommandSourceStack> context, String argument,
            Consumer<PlayerChatMessage> delivery, Operation<Void> original) {
        var player = context.getSource().getPlayer();
        String input = context.getInput();
        if (player == null || !input.startsWith("global ")) {
            original.call(context, argument, delivery);
            return;
        }
        String round = QuestEvents.roundId();
        Consumer<PlayerChatMessage> trackedDelivery = message -> {
            delivery.accept(message);
            QuestEvents.globalMessage(player, input.substring("global ".length()).strip(), round);
        };
        original.call(context, argument, trackedDelivery);
    }
}
