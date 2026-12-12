package dev.minihub.quests.engine;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import dev.minihub.quests.BingoCommands;
import dev.minihub.quests.EngineBridge;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/**
 * Engine branches of the command tree (built by {@link BingoCommands}): player commands join/leave/card/status,
 * operator commands start/stop/lobby/set, plus the old spellings (/join, /leave, /card, /minihubquests match ...).
 * Registered only while the engine is {@link Engine#active()}.
 */
public final class EngineCommands {
    private EngineCommands() {}

    public static void playerCommands(LiteralArgumentBuilder<CommandSourceStack> root) {
        root.then(join(Commands.literal("join")));
        root.then(Commands.literal("leave").executes(ctx -> leave(ctx.getSource())));
        root.then(Commands.literal("card").executes(ctx -> card(ctx.getSource())));
        root.then(Commands.literal("status").executes(ctx -> Engine.status(ctx.getSource())));
    }

    public static void operatorCommands(LiteralArgumentBuilder<CommandSourceStack> root) {
        root.then(Commands.literal("reroll").requires(EngineBridge::canConfigure)
            .executes(ctx -> BingoCommands.reply(ctx.getSource(), Engine.reroll(ctx.getSource().getPlayer()), "Карточка обновлена.")));
        root.then(Commands.literal("start").requires(EngineBridge::canConfigure)
            .executes(ctx -> BingoCommands.reply(ctx.getSource(), Engine.startMatch(),
                "Запуск матча: делим лобби на команды и ищем места старта.")));
        root.then(Commands.literal("pause").requires(EngineBridge::canConfigure)
            .executes(ctx -> BingoCommands.reply(ctx.getSource(), Engine.pause(true), null)));
        root.then(Commands.literal("resume").requires(EngineBridge::canConfigure)
            .executes(ctx -> BingoCommands.reply(ctx.getSource(), Engine.pause(false), null)));
        root.then(Commands.literal("extend").requires(EngineBridge::canConfigure)
            .then(Commands.argument("minutes", com.mojang.brigadier.arguments.IntegerArgumentType.integer(5, 15))
                .executes(ctx -> BingoCommands.reply(ctx.getSource(),
                    Engine.extend(com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "minutes")), null))));
        root.then(Commands.literal("finish").requires(EngineBridge::canConfigure)
            .executes(ctx -> BingoCommands.reply(ctx.getSource(), Engine.finishNow(), null)));
        root.then(Commands.literal("again").requires(EngineBridge::canConfigure)
            .executes(ctx -> BingoCommands.reply(ctx.getSource(), Engine.again(), "Новый матч запускается.")));
        root.then(Commands.literal("eventnow").requires(EngineBridge::canConfigure)
            .executes(ctx -> BingoCommands.eventNow(ctx.getSource())));
        root.then(Commands.literal("bonus").requires(EngineBridge::canConfigure)
            .executes(ctx -> BingoCommands.bonus(ctx.getSource())));
        root.then(Commands.literal("stop").requires(EngineBridge::canConfigure)
            .executes(ctx -> BingoCommands.reply(ctx.getSource(), Engine.stopMatch(), "Матч остановлен.")));
        // The bare word only explains: "lobby all" stops a running match, so it must never be one early Enter away.
        root.then(Commands.literal("lobby").requires(EngineBridge::canConfigure)
            .executes(ctx -> BingoCommands.usage(ctx.getSource(), "lobby"))
            .then(Commands.literal("all")
                .executes(ctx -> BingoCommands.reply(ctx.getSource(), Engine.backToLobby(), "Все игроки матча возвращены в лобби.")))
            .then(Commands.literal("set").executes(ctx -> setLobby(ctx.getSource()))));
        root.then(modePresets());
        root.then(Commands.literal("set").requires(EngineBridge::canConfigure)
            .executes(ctx -> Engine.options(ctx.getSource()))
            .then(Commands.argument("option", StringArgumentType.word())
                .suggests(EngineCommands::suggestOptions)
                .executes(ctx -> Engine.option(ctx.getSource(), StringArgumentType.getString(ctx, "option")))
                .then(Commands.argument("value", StringArgumentType.greedyString())
                    .suggests(EngineCommands::suggestValues)
                    .executes(ctx -> Engine.setOption(ctx.getSource(), StringArgumentType.getString(ctx, "option"),
                        StringArgumentType.getString(ctx, "value"))))));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> modePresets() {
        var branch = Commands.literal("modepreset").requires(EngineBridge::canConfigure);
        branch.then(Commands.literal("events").executes(ctx -> Engine.modePreset(ctx.getSource(), "events", "")));
        branch.then(Commands.literal("save").then(Commands.argument("name", StringArgumentType.greedyString())
            .executes(ctx -> Engine.modePreset(ctx.getSource(), "save", StringArgumentType.getString(ctx, "name")))));
        for (String action : List.of("load", "update", "delete")) {
            branch.then(Commands.literal(action).then(Commands.argument("id", StringArgumentType.word())
                .executes(ctx -> Engine.modePreset(ctx.getSource(), action, StringArgumentType.getString(ctx, "id")))));
        }
        return branch;
    }

    /** /minihubquests match ... as before (same nodes and permissions). */
    public static void legacyMatch(LiteralArgumentBuilder<CommandSourceStack> root) {
        root.then(Commands.literal("match")
            .then(Commands.literal("status").executes(ctx -> Engine.status(ctx.getSource())))
            .then(Commands.literal("start").requires(EngineBridge::canConfigure)
                .executes(ctx -> BingoCommands.reply(ctx.getSource(), Engine.startMatch(),
                    "Запуск матча: делим лобби на команды и ищем места старта.")))
            .then(Commands.literal("stop").requires(EngineBridge::canConfigure)
                .executes(ctx -> BingoCommands.reply(ctx.getSource(), Engine.stopMatch(), "Матч остановлен.")))
            .then(Commands.literal("lobby").requires(EngineBridge::canConfigure)
                .executes(ctx -> BingoCommands.reply(ctx.getSource(), Engine.backToLobby(), "Все игроки матча возвращены в лобби.")))
            .then(Commands.literal("setlobby").requires(source -> source.getPlayer() != null && EngineBridge.canConfigure(source))
                .executes(ctx -> setLobby(ctx.getSource())))
            .then(Commands.literal("set").requires(EngineBridge::canConfigure)
                .then(Commands.argument("option", StringArgumentType.word())
                    .suggests(EngineCommands::suggestOptions)
                    .then(Commands.argument("value", StringArgumentType.greedyString())
                        .suggests(EngineCommands::suggestValues)
                        .executes(ctx -> Engine.setOption(ctx.getSource(), StringArgumentType.getString(ctx, "option"),
                            StringArgumentType.getString(ctx, "value")))))));
    }

    /**
     * Short top-level spellings: /card while the engine runs; /join and /leave (the HUD sends "join &lt;team&gt;") only
     * when /bingo is ours too, so they never collide with the Bingo mod's commands.
     */
    public static void aliases(CommandDispatcher<CommandSourceStack> dispatcher) {
        if (!Engine.active()) return;
        dispatcher.register(Commands.literal("card").executes(ctx -> card(ctx.getSource())));
        if (!Engine.ownsBingoRoot()) return;
        dispatcher.register(join(Commands.literal("join")));
        dispatcher.register(Commands.literal("leave").executes(ctx -> leave(ctx.getSource())));
    }

    /** The root alone: to the lobby spot, with a hint where the commands are. */
    public static int enterLobby(CommandSourceStack source, ServerPlayer player) {
        String error = Engine.bingo(player);
        if (error != null) return BingoCommands.fail(source, error);
        String root = BingoCommands.root();
        BingoCommands.ok(source, "Ты в лобби Бинго.");
        return BingoCommands.info(source, Component.literal("Выбрать команду: ").withStyle(ChatFormatting.GRAY)
            .append(BingoCommands.link(root + " join <цвет>", root + " join ", ChatFormatting.YELLOW,
                "red, blue, green, yellow, aqua, pink, orange, gray"))
            .append(Component.literal(" · все команды: ").withStyle(ChatFormatting.GRAY))
            .append(BingoCommands.link(root + " help", root + " help", ChatFormatting.YELLOW, "Список команд Бинго")));
    }

    // ---------------------------------------------------------------- handlers

    private static LiteralArgumentBuilder<CommandSourceStack> join(LiteralArgumentBuilder<CommandSourceStack> node) {
        return node.executes(ctx -> BingoCommands.usage(ctx.getSource(), "join"))
            .then(Commands.argument("team", StringArgumentType.word())
                .suggests(EngineCommands::suggestTeams)
                .executes(ctx -> join(ctx.getSource(), StringArgumentType.getString(ctx, "team"))));
    }

    private static int join(CommandSourceStack source, String team) {
        var player = source.getPlayer();
        if (player == null) return BingoCommands.fail(source, "Эту команду вводит игрок в игре.");
        return BingoCommands.reply(source, Engine.join(player, team), null);
    }

    private static int leave(CommandSourceStack source) {
        var player = source.getPlayer();
        if (player == null) return BingoCommands.fail(source, "Эту команду вводит игрок в игре.");
        return BingoCommands.reply(source, Engine.leave(player), null);
    }

    private static int card(CommandSourceStack source) {
        var player = source.getPlayer();
        if (player == null) return BingoCommands.fail(source, "Эту команду вводит игрок в игре.");
        return CardMenu.open(player) ? 1 : 0;
    }

    private static int setLobby(CommandSourceStack source) {
        var player = source.getPlayer();
        if (player == null) return BingoCommands.fail(source, "Точку лобби ставит игрок там, где стоит.");
        return Engine.setLobby(source, player);
    }

    private static CompletableFuture<Suggestions> suggestTeams(CommandContext<CommandSourceStack> ctx, SuggestionsBuilder builder) {
        String typed = builder.getRemainingLowerCase();
        for (TeamPreset preset : TeamPreset.values()) {
            if (preset.key.startsWith(typed)) builder.suggest(preset.key, Component.literal(preset.title));
        }
        return builder.buildFuture();
    }

    private static CompletableFuture<Suggestions> suggestOptions(CommandContext<CommandSourceStack> ctx, SuggestionsBuilder builder) {
        String typed = builder.getRemainingLowerCase();
        for (String option : EngineConfig.OPTIONS) {
            if (option.toLowerCase(Locale.ROOT).startsWith(typed)) builder.suggest(option, Component.literal(EngineConfig.label(option)));
        }
        return builder.buildFuture();
    }

    private static CompletableFuture<Suggestions> suggestValues(CommandContext<CommandSourceStack> ctx, SuggestionsBuilder builder) {
        String option;
        try {
            option = EngineConfig.canonical(StringArgumentType.getString(ctx, "option"));
        } catch (IllegalArgumentException missing) {
            option = null;
        }
        if (option == null) return builder.buildFuture();
        String typed = builder.getRemainingLowerCase();
        for (String value : EngineConfig.suggestions(option)) {
            if (value.startsWith(typed)) builder.suggest(value, Component.literal(EngineConfig.valueHint(option, value)));
        }
        return builder.buildFuture();
    }
}
