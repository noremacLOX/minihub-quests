package dev.minihub.quests;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import dev.minihub.quests.engine.Engine;
import dev.minihub.quests.engine.EngineCommands;
import dev.minihub.questwire.AdminWire;
import dev.minihub.questwire.JournalState;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.function.ToIntFunction;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerPlayer;

/**
 * Every chat command of the mod. Roots: "/bn" always, "/bingo" while our own engine runs and the Bingo mod is absent
 * (that mod owns /bingo). Both roots carry the same tree. The old "/minihubquests" root stays registered unchanged for
 * installed HUDs (they send "minihubquests journal|shop|settings|admin") and is not listed in the help.
 * Operator nodes use {@link QuestsMod#canConfigure} and are hidden from everybody else.
 */
public final class BingoCommands {
    static final String SHORT_ROOT = "bn", ENGINE_ROOT = "bingo", LEGACY_ROOT = "minihubquests";
    private static final List<String> DISTANCE_PRODUCTS = List.of("scatter", "scatter_short", "gather");

    /** One help line: key is the path after the root ("" = the root alone, "shop limit"), args the placeholders. */
    private record Help(String key, String args, String brief, String detail, String example, boolean op, boolean engine) {
        boolean visible(CommandSourceStack source) {
            return (!engine || Engine.active()) && (!op || QuestsMod.canConfigure(source));
        }

        String usage() {
            return root() + (key.isEmpty() ? "" : " " + key) + (args.isEmpty() ? "" : " " + args);
        }

        String typed() {
            return root() + (key.isEmpty() ? "" : " " + key) + (args.isEmpty() ? "" : " ");
        }
    }

    private static final List<Help> HELP = List.of(
        new Help("", "", "перейти в лобби Бинго",
            "Переносит тебя на точку лобби. Во время своего матча не работает: вернёшься после его конца.", "", false, true),
        new Help("help", "[команда]", "список команд",
            "Без слова показывает все команды, со словом подробности по одной.", "help join", false, false),
        new Help("join", "<команда>", "выбрать команду",
            "Работает в лобби, пока матч не начался. Цвета: red, blue, green, yellow, aqua, pink, orange, gray.",
            "join red", false, true),
        new Help("leave", "", "выйти из команды", "Только в лобби, пока матч не начался.", "leave", false, true),
        new Help("card", "", "карта бинго в сундуке",
            "Клетки текущего матча и счёт команд. Удобно, если HUD не установлен.", "card", false, true),
        new Help("status", "", "что сейчас с матчем", "Фаза, цель, время, команды и счёт.", "status", false, true),
        new Help("journal", "", "журнал заданий", "Открывается в игровом мире Бинго, пока идёт раунд.", "journal", false, false),
        new Help("shop", "", "магазин", "Открыт в лобби Бинго и во время матча в игровом мире.", "shop", false, false),
        new Help("settings", "", "настройки HUD",
            "Размер окна, тема, масштаб подсказок и эффект. Нужен клиентский мод MiniHub Quests HUD.", "settings", false, false),
        new Help("map", "", "карта последнего матча", "Открывается в HUD: маршруты и клетки последнего матча.", "map", false, false),
        new Help("history", "", "история матчей", "Открывается в HUD: прошлые матчи и их итоги.", "history", false, false),
        new Help("stats", "<ник>", "статистика игрока",
            "Смерти, мобы, блоки, путь и клетки игрока за последний матч.", "stats Steve", false, false),
        new Help("coins", "", "мой баланс монет", "Сколько у тебя монет и сколько помещается в кошелёк.", "coins", false, false),

        new Help("start", "", "запустить матч",
            "Берёт игроков из лобби, делит на команды и ищет места старта.", "start", true, true),
        new Help("stop", "", "остановить матч", "Матч заканчивается без победителя и без призов.", "stop", true, true),
        new Help("lobby all", "", "вернуть всех в лобби",
            "Игроки матча возвращаются в лобби. Идущий матч останавливается без победителя и без призов.", "lobby all", true, true),
        new Help("lobby set", "", "лобби здесь",
            "Запоминает твою позицию и направление взгляда как точку лобби.", "lobby set", true, true),
        new Help("set", "[настройка] [значение]", "настройки матча",
            "Без слов: таблица всех настроек. С названием: значение сейчас и что можно. Со значением: сохранить.",
            "set lockout on", true, true),
        new Help("mode", "[shared|personal|same|team]", "режим карточек заданий",
            "shared · общая гонка, personal · личные карточки, same · одинаковые для всех, team · по командам. "
                + "Без слова показывает текущий. Действует со следующей карточки.", "mode team", true, false),
        new Help("coins balance", "<игрок>", "баланс игрока", "Сколько монет у игрока онлайн.", "coins balance Steve", true, false),
        new Help("coins give", "<игрок> <число>", "выдать монеты",
            "Добавляет монеты, кошелёк вмещает до " + JournalState.COIN_LIMIT + ".", "coins give Steve 50", true, false),
        new Help("coins take", "<игрок> <число>", "забрать монеты", "Списывает монеты, ниже нуля не уходит.",
            "coins take Steve 20", true, false),
        new Help("coins set", "<игрок> <число>", "задать баланс",
            "Ставит баланс ровно на число (0-" + JournalState.COIN_LIMIT + ").", "coins set Steve 100", true, false),
        new Help("shop limit", "<товар> [player|round <число>]", "лимиты покупок",
            "Без числа показывает лимиты товара. player · на одного игрока за раунд, round · на всех за раунд, 0 · без лимита.",
            "shop limit scatter player 2", true, false),
        new Help("shop distance", "<товар> [<от> <до>]", "дальность телепорта",
            "Для scatter, scatter_short и gather: на сколько блоков переносит товар. Без чисел показывает текущую.",
            "shop distance scatter 300 800", true, false),
        new Help("shop delay", "[секунды]", "задержка перед телепортом",
            "Сколько секунд игрок ждёт телепорт из магазина (0-" + AdminWire.MAX_TELEPORT_SECONDS + ").", "shop delay 5", true, false),
        new Help("history keep", "[число]", "сколько матчей хранить",
            "Сколько последних матчей держит история (1-" + QuestAdmin.MAX_ITOGI_KEEP + "). Без числа показывает текущее.",
            "history keep 50", true, false),
        new Help("admin", "", "панель ведущего", "Все настройки квестов, магазина и ивентов в окне HUD.", "admin", true, false));

    private BingoCommands() {}

    /** Root shown in the help and hints: "/bingo" when it is ours, else "/bn". */
    public static String root() {
        return "/" + (Engine.ownsBingoRoot() ? ENGINE_ROOT : SHORT_ROOT);
    }

    static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(tree(SHORT_ROOT));
        if (Engine.ownsBingoRoot()) dispatcher.register(tree(ENGINE_ROOT));
        dispatcher.register(legacy());
        EngineCommands.aliases(dispatcher);
    }

    // ---------------------------------------------------------------- the tree

    private static LiteralArgumentBuilder<CommandSourceStack> tree(String name) {
        var root = Commands.literal(name).executes(ctx -> rootCommand(ctx.getSource()));
        root.then(Commands.literal("help").executes(ctx -> help(ctx.getSource(), ""))
            .then(Commands.argument("command", StringArgumentType.greedyString())
                .suggests((ctx, builder) -> suggestHelp(ctx.getSource(), builder))
                .executes(ctx -> help(ctx.getSource(), StringArgumentType.getString(ctx, "command")))));
        if (Engine.active()) EngineCommands.playerCommands(root);
        root.then(Commands.literal("journal").executes(ctx -> asPlayer(ctx.getSource(), BingoCommands::openJournal)));
        root.then(shop());
        root.then(Commands.literal("settings").executes(ctx -> asPlayer(ctx.getSource(), BingoCommands::openSettings)));
        root.then(Commands.literal("map").executes(ctx -> asPlayer(ctx.getSource(), player -> ItogiArchive.open(player, false))));
        root.then(Commands.literal("history").executes(ctx -> asPlayer(ctx.getSource(), player -> ItogiArchive.open(player, true)))
            .then(Commands.literal("keep").requires(QuestsMod::canConfigure).executes(ctx -> keepShow(ctx.getSource()))
                .then(Commands.argument("count", IntegerArgumentType.integer(1, QuestAdmin.MAX_ITOGI_KEEP))
                    .executes(ctx -> keepSet(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "count"))))));
        root.then(Commands.literal("stats").executes(ctx -> usage(ctx.getSource(), "stats"))
            .then(statsPlayer()));
        root.then(coins());
        root.then(modes(Commands.literal("mode").requires(QuestsMod::canConfigure)));
        root.then(Commands.literal("admin").requires(QuestsMod::canConfigure)
            .executes(ctx -> asPlayer(ctx.getSource(), QuestAdmin::open)));
        if (Engine.active()) EngineCommands.operatorCommands(root);
        root.then(Commands.argument("command", StringArgumentType.greedyString())
            .executes(ctx -> unknown(ctx.getSource(), StringArgumentType.getString(ctx, "command"))));
        return root;
    }

    private static LiteralArgumentBuilder<CommandSourceStack> shop() {
        return Commands.literal("shop").executes(ctx -> asPlayer(ctx.getSource(), BingoCommands::openShop))
            .then(Commands.literal("limit").requires(QuestsMod::canConfigure).executes(ctx -> usage(ctx.getSource(), "shop limit"))
                .then(Commands.argument("product", StringArgumentType.word())
                    .suggests((ctx, builder) -> suggestProducts(QuestAdmin.productIds(), builder))
                    .executes(ctx -> limitShow(ctx.getSource(), StringArgumentType.getString(ctx, "product")))
                    .then(limitScope("player", false))
                    .then(limitScope("round", true))))
            .then(Commands.literal("distance").requires(QuestsMod::canConfigure).executes(ctx -> usage(ctx.getSource(), "shop distance"))
                .then(Commands.argument("product", StringArgumentType.word())
                    .suggests((ctx, builder) -> suggestProducts(DISTANCE_PRODUCTS, builder))
                    .executes(ctx -> distanceShow(ctx.getSource(), StringArgumentType.getString(ctx, "product")))
                    .then(Commands.argument("min", LongArgumentType.longArg(1)).executes(ctx -> usage(ctx.getSource(), "shop distance"))
                        .then(Commands.argument("max", LongArgumentType.longArg(1))
                            .executes(ctx -> distanceSet(ctx.getSource(), StringArgumentType.getString(ctx, "product"),
                                LongArgumentType.getLong(ctx, "min"), LongArgumentType.getLong(ctx, "max")))))))
            .then(Commands.literal("delay").requires(QuestsMod::canConfigure).executes(ctx -> delayShow(ctx.getSource()))
                .then(Commands.argument("seconds", IntegerArgumentType.integer(0, AdminWire.MAX_TELEPORT_SECONDS))
                    .executes(ctx -> delaySet(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "seconds")))));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> limitScope(String scope, boolean round) {
        return Commands.literal(scope).executes(ctx -> usage(ctx.getSource(), "shop limit"))
            .then(Commands.argument("count", IntegerArgumentType.integer(0))
                .executes(ctx -> limitSet(ctx.getSource(), StringArgumentType.getString(ctx, "product"),
                    IntegerArgumentType.getInteger(ctx, "count"), round)));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> coins() {
        return Commands.literal("coins").executes(ctx -> asPlayer(ctx.getSource(), player -> coinBalance(ctx.getSource(), player)))
            .then(Commands.literal("balance").executes(ctx -> asPlayer(ctx.getSource(), player -> coinBalance(ctx.getSource(), player)))
                .then(Commands.argument("player", EntityArgument.player()).requires(QuestsMod::canConfigure)
                    .executes(ctx -> coinBalance(ctx.getSource(), EntityArgument.getPlayer(ctx, "player")))))
            .then(coinChange("give", 1))
            .then(coinChange("take", 1))
            .then(coinChange("set", 0));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> coinChange(String kind, int min) {
        return Commands.literal(kind).requires(QuestsMod::canConfigure).executes(ctx -> usage(ctx.getSource(), "coins " + kind))
            .then(Commands.argument("player", EntityArgument.player()).executes(ctx -> usage(ctx.getSource(), "coins " + kind))
                .then(Commands.argument("amount", IntegerArgumentType.integer(min, JournalState.COIN_LIMIT))
                    .executes(ctx -> changeCoins(ctx.getSource(), EntityArgument.getPlayer(ctx, "player"),
                        IntegerArgumentType.getInteger(ctx, "amount"), kind))));
    }

    private static com.mojang.brigadier.builder.RequiredArgumentBuilder<CommandSourceStack, String> statsPlayer() {
        return Commands.argument("player", StringArgumentType.word())
            .suggests((ctx, builder) -> SharedSuggestionProvider.suggest(
                !ItogiArchive.lastNames().isEmpty() ? ItogiArchive.lastNames()
                    : QuestsMod.ROUNDS.lastMatch() == null ? List.<String>of() : QuestsMod.ROUNDS.lastMatch().names(), builder))
            .executes(ctx -> showMatchStats(ctx.getSource(), StringArgumentType.getString(ctx, "player")));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> modes(LiteralArgumentBuilder<CommandSourceStack> node) {
        return node.executes(ctx -> showModes(ctx.getSource()))
            .then(Commands.literal("shared").executes(ctx -> setMode(ctx.getSource(), QuestRounds.Mode.SHARED)))
            .then(Commands.literal("personal").executes(ctx -> setMode(ctx.getSource(), QuestRounds.Mode.PERSONAL)))
            .then(Commands.literal("same").executes(ctx -> setMode(ctx.getSource(), QuestRounds.Mode.LEGACY)))
            .then(Commands.literal("team").executes(ctx -> setMode(ctx.getSource(), QuestRounds.Mode.TEAM)));
    }

    /** The old root, same nodes and permissions as before (HUD discovery reads journal, shop, settings, admin). */
    private static LiteralArgumentBuilder<CommandSourceStack> legacy() {
        var root = Commands.literal(LEGACY_ROOT)
            .executes(ctx -> QuestMenu.open(ctx.getSource().getPlayerOrException(), false))
            .then(Commands.literal("journal")
                .requires(source -> source.getPlayer() != null && QuestsMod.canOpenQuests(source.getPlayer()))
                .executes(ctx -> QuestMenu.open(ctx.getSource().getPlayerOrException(), false)))
            .then(Commands.literal("shop")
                .requires(source -> source.getPlayer() != null
                    && QuestShop.area(source.getPlayer()) != QuestShop.Area.CLOSED)
                .executes(ctx -> QuestMenu.open(ctx.getSource().getPlayerOrException(), true)))
            .then(Commands.literal("settings")
                .requires(source -> source.getPlayer() != null && QuestJournal.canOpenSettings(source.getPlayer()))
                .executes(ctx -> QuestJournal.openSettings(ctx.getSource().getPlayerOrException())))
            .then(Commands.literal("admin")
                .requires(QuestsMod::canConfigure)
                .executes(ctx -> QuestAdmin.open(ctx.getSource().getPlayerOrException())))
            .then(Commands.literal("map")
                .requires(source -> source.getPlayer() != null)
                .executes(ctx -> ItogiArchive.open(ctx.getSource().getPlayerOrException(), false)))
            .then(Commands.literal("history")
                .requires(source -> source.getPlayer() != null)
                .executes(ctx -> ItogiArchive.open(ctx.getSource().getPlayerOrException(), true)))
            .then(Commands.literal("itogikeep")
                .requires(QuestsMod::canConfigure)
                .executes(ctx -> keepShow(ctx.getSource()))
                .then(Commands.argument("count", IntegerArgumentType.integer(1, QuestAdmin.MAX_ITOGI_KEEP))
                    .executes(ctx -> keepSet(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "count")))))
            .then(Commands.literal("stats").then(statsPlayer()))
            .then(Commands.literal("coins")
                .then(Commands.literal("balance")
                    .executes(ctx -> coinBalance(ctx.getSource(), ctx.getSource().getPlayerOrException()))
                    .then(Commands.argument("player", EntityArgument.player())
                        .executes(ctx -> coinBalance(ctx.getSource(), EntityArgument.getPlayer(ctx, "player")))))
                .then(Commands.literal("give")
                    .requires(QuestsMod::canConfigure)
                    .then(Commands.argument("player", EntityArgument.player())
                        .then(Commands.argument("amount", IntegerArgumentType.integer(1, JournalState.COIN_LIMIT))
                            .executes(ctx -> changeCoins(ctx.getSource(), EntityArgument.getPlayer(ctx, "player"),
                                IntegerArgumentType.getInteger(ctx, "amount"), "give"))))))
            .then(Commands.literal("shopdistance")
                .requires(QuestsMod::canConfigure)
                .then(Commands.argument("product", StringArgumentType.word())
                    .suggests((ctx, builder) -> SharedSuggestionProvider.suggest(DISTANCE_PRODUCTS, builder))
                    .then(Commands.argument("min", LongArgumentType.longArg(1))
                        .then(Commands.argument("max", LongArgumentType.longArg(1))
                            .executes(ctx -> distanceSet(ctx.getSource(), StringArgumentType.getString(ctx, "product"),
                                LongArgumentType.getLong(ctx, "min"), LongArgumentType.getLong(ctx, "max")))))))
            .then(Commands.literal("teleportwarning")
                .requires(QuestsMod::canConfigure)
                .executes(ctx -> delayShow(ctx.getSource()))
                .then(Commands.argument("seconds", IntegerArgumentType.integer(0, AdminWire.MAX_TELEPORT_SECONDS))
                    .executes(ctx -> delaySet(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "seconds")))))
            .then(Commands.literal("shoplimit")
                .requires(QuestsMod::canConfigure)
                .then(Commands.argument("product", StringArgumentType.word())
                    .suggests((ctx, builder) -> SharedSuggestionProvider.suggest(QuestAdmin.productIds(), builder))
                    .executes(ctx -> limitShow(ctx.getSource(), StringArgumentType.getString(ctx, "product")))
                    .then(limitScope("player", false))
                    .then(limitScope("round", true))))
            .then(modes(Commands.literal("mode").requires(QuestsMod::canConfigure)));
        if (Engine.active()) EngineCommands.legacyMatch(root);
        return root;
    }

    // ---------------------------------------------------------------- shared reply helpers

    public static int ok(CommandSourceStack source, String text) {
        source.sendSuccess(() -> Component.literal(text).withStyle(ChatFormatting.GREEN), false);
        return 1;
    }

    public static int info(CommandSourceStack source, Component text) {
        source.sendSuccess(() -> text, false);
        return 1;
    }

    public static int fail(CommandSourceStack source, String text) {
        source.sendFailure(Component.literal(text));
        return 0;
    }

    /** Engine style: a Russian error, or null for success (then the optional green success text). */
    public static int reply(CommandSourceStack source, String error, String success) {
        if (error != null) return fail(source, error);
        if (success != null) ok(source, success);
        return 1;
    }

    /** Gold heading line. */
    public static MutableComponent heading(String text) {
        return Component.literal(text).withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD);
    }

    /** Clickable text: puts the command into the chat line (without sending it), hover shows the hint. */
    public static MutableComponent link(String shown, String command, ChatFormatting color, String hover) {
        return Component.literal(shown).withStyle(style -> style.withColor(color)
            .withClickEvent(new ClickEvent.SuggestCommand(command))
            .withHoverEvent(new HoverEvent.ShowText(Component.literal(hover))));
    }

    /** One-line hint for incomplete usage, pointing to the help line of the command. */
    public static int usage(CommandSourceStack source, String key) {
        var entry = HELP.stream().filter(help -> help.key.equals(key)).findFirst().orElse(null);
        if (entry == null) {
            // A group word without its own action ("lobby"): offer each sub-command, nothing runs.
            var choices = Component.literal("Уточни: ").withStyle(ChatFormatting.GRAY);
            boolean any = false;
            for (var sub : HELP) {
                if (!sub.key.startsWith(key + " ") || !sub.visible(source)) continue;
                if (any) choices.append(Component.literal(" · ").withStyle(ChatFormatting.DARK_GRAY));
                choices.append(link(sub.usage(), sub.typed(), ChatFormatting.YELLOW, sub.detail))
                    .append(Component.literal(" - " + sub.brief).withStyle(ChatFormatting.GRAY));
                any = true;
            }
            if (!any) return fail(source, "Не хватает данных. Все команды: " + root() + " help");
            source.sendFailure(choices);
            return 0;
        }
        source.sendFailure(Component.literal("Не хватает данных. Так: ")
            .append(link(entry.usage(), entry.typed(), ChatFormatting.YELLOW, entry.detail))
            .append(link("  подробнее", root() + " help " + key, ChatFormatting.GRAY, root() + " help " + key)));
        return 0;
    }

    private static int asPlayer(CommandSourceStack source, ToIntFunction<ServerPlayer> action) {
        var player = source.getPlayer();
        if (player == null) return fail(source, "Эту команду вводит игрок в игре.");
        return action.applyAsInt(player);
    }

    // ---------------------------------------------------------------- help

    private static int rootCommand(CommandSourceStack source) {
        var player = source.getPlayer();
        if (player != null && Engine.active()) return EngineCommands.enterLobby(source, player);
        return help(source, "");
    }

    private static int help(CommandSourceStack source, String query) {
        String wanted = query.trim().toLowerCase(Locale.ROOT).replaceFirst("^/", "")
            .replaceFirst("^(" + ENGINE_ROOT + "|" + SHORT_ROOT + ")(\\s+|$)", "").trim();
        if (wanted.isEmpty()) return helpPage(source);
        var found = new ArrayList<Help>();
        for (var entry : HELP) {
            if (entry.visible(source) && (entry.key.equals(wanted) || entry.key.startsWith(wanted + " "))) found.add(entry);
        }
        if (found.isEmpty()) {
            for (var entry : HELP) if (entry.visible(source) && !entry.key.isEmpty() && entry.key.startsWith(wanted)) found.add(entry);
        }
        if (found.isEmpty()) {
            source.sendFailure(Component.literal("Нет команды «" + wanted + "». Все команды: ")
                .append(link(root() + " help", root() + " help", ChatFormatting.YELLOW, "Открыть список команд")));
            return 0;
        }
        for (var entry : found) {
            var head = link(entry.usage(), entry.typed(), ChatFormatting.YELLOW, "Нажми, чтобы вставить в чат");
            if (entry.op) head.append(Component.literal("  для ведущего").withStyle(ChatFormatting.DARK_AQUA));
            info(source, head);
            info(source, Component.literal("  " + entry.detail).withStyle(ChatFormatting.GRAY));
            if (!entry.example.isEmpty()) {
                String example = root() + " " + entry.example;
                info(source, Component.literal("  Пример: ").withStyle(ChatFormatting.GRAY)
                    .append(link(example, example, ChatFormatting.WHITE, "Нажми, чтобы вставить пример в чат")));
            }
        }
        return 1;
    }

    private static int helpPage(CommandSourceStack source) {
        info(source, heading("Bingo Night · команды"));
        info(source, Component.literal("Игроку").withStyle(ChatFormatting.GOLD));
        for (var entry : HELP) if (!entry.op && entry.visible(source)) info(source, helpLine(entry));
        if (QuestsMod.canConfigure(source)) {
            info(source, Component.literal("Ведущему").withStyle(ChatFormatting.GOLD));
            for (var entry : HELP) if (entry.op && entry.visible(source)) info(source, helpLine(entry));
        }
        info(source, Component.literal("Наведи на строку: подробности. Нажми: команда появится в чате.")
            .withStyle(ChatFormatting.DARK_GRAY));
        return 1;
    }

    private static Component helpLine(Help entry) {
        var hover = Component.literal(entry.usage()).withStyle(ChatFormatting.YELLOW)
            .append(Component.literal("\n" + entry.detail).withStyle(ChatFormatting.WHITE));
        if (!entry.example.isEmpty()) {
            hover.append(Component.literal("\nПример: ").withStyle(ChatFormatting.GRAY))
                .append(Component.literal(root() + " " + entry.example).withStyle(ChatFormatting.YELLOW));
        }
        return Component.literal(" " + entry.usage()).withStyle(ChatFormatting.YELLOW)
            .append(Component.literal(" - " + entry.brief).withStyle(ChatFormatting.GRAY))
            .withStyle(style -> style.withClickEvent(new ClickEvent.SuggestCommand(entry.typed()))
                .withHoverEvent(new HoverEvent.ShowText(hover)));
    }

    private static CompletableFuture<Suggestions> suggestHelp(CommandSourceStack source, SuggestionsBuilder builder) {
        String typed = builder.getRemainingLowerCase();
        for (var entry : HELP) {
            if (!entry.key.isEmpty() && entry.visible(source) && entry.key.startsWith(typed)) {
                builder.suggest(entry.key, Component.literal(entry.brief));
            }
        }
        return builder.buildFuture();
    }

    private static int unknown(CommandSourceStack source, String typed) {
        String word = typed.trim().split("\\s+")[0].toLowerCase(Locale.ROOT);
        var known = HELP.stream().filter(entry -> !entry.key.isEmpty() && entry.key.split(" ")[0].equals(word)).findFirst();
        if (known.isPresent() && known.get().engine && !Engine.active()) {
            return fail(source, "Команда «" + word + "» работает только со своим движком Бинго, а сейчас матчи ведёт мод Bingo.");
        }
        if (known.isPresent() && known.get().op && !QuestsMod.canConfigure(source)) {
            return fail(source, "Команда «" + word + "» только для ведущего.");
        }
        source.sendFailure(Component.literal("Неизвестная команда «" + word + "». Все команды: ")
            .append(link(root() + " help", root() + " help", ChatFormatting.YELLOW, "Открыть список команд")));
        return 0;
    }

    // ---------------------------------------------------------------- player commands

    private static int openJournal(ServerPlayer player) {
        if (!QuestsMod.canOpenQuests(player)) {
            player.sendSystemMessage(Component.literal("Журнал открывается в игровом мире Бинго, пока идёт раунд.")
                .withStyle(ChatFormatting.RED));
            return 0;
        }
        return QuestMenu.open(player, false);
    }

    private static int openShop(ServerPlayer player) {
        if (QuestShop.area(player) == QuestShop.Area.CLOSED) {
            player.sendSystemMessage(Component.literal("Магазин открыт в лобби Бинго и во время матча в игровом мире.")
                .withStyle(ChatFormatting.RED));
            return 0;
        }
        return QuestMenu.open(player, true);
    }

    private static int openSettings(ServerPlayer player) {
        if (!QuestJournal.canOpenSettings(player)) {
            player.sendSystemMessage(Component.literal("Настройки открываются в клиентском моде MiniHub Quests HUD.")
                .withStyle(ChatFormatting.RED));
            return 0;
        }
        return QuestJournal.openSettings(player);
    }

    private static int showMatchStats(CommandSourceStack source, String name) {
        var archived = ItogiArchive.statsLines(name);
        if (archived != null && !archived.isEmpty()) {
            for (var line : archived) source.sendSuccess(() -> line, false);
            return 1;
        }
        var snapshot = QuestsMod.ROUNDS.lastMatch();
        if (snapshot == null) return fail(source, "Итогов завершённого матча Бинго пока нет.");
        var details = snapshot.details(name);
        if (details.isEmpty()) return fail(source, "Игрока «" + name + "» нет в итогах последнего матча.");
        for (var line : details) source.sendSuccess(() -> line, false);
        return 1;
    }

    private static int coinBalance(CommandSourceStack source, ServerPlayer player) {
        var account = QuestsMod.session(player).account;
        String name = player.getGameProfile().name();
        if (account == null) return fail(source, "Кошелёк игрока " + name + " недоступен.");
        int coins = account.coins();
        String who = source.getPlayer() == player ? "У тебя" : "У игрока " + name;
        info(source, Component.literal(who + ": ").withStyle(ChatFormatting.GRAY)
            .append(Component.literal(coins + " монет").withStyle(ChatFormatting.GOLD))
            .append(Component.literal(" из " + JournalState.COIN_LIMIT).withStyle(ChatFormatting.GRAY)));
        return Math.max(1, coins);
    }

    // ---------------------------------------------------------------- operator commands

    public static int eventNow(CommandSourceStack source) {
        if (!QuestsMod.canConfigure(source) || Engine.phase() != Engine.Phase.LIVE) return fail(source, "Матч не идёт.");
        return reply(source, BingoMatchEvents.startNow(source.getServer()), "Ивент запущен.");
    }

    public static int bonus(CommandSourceStack source) {
        if (!QuestsMod.canConfigure(source) || Engine.phase() != Engine.Phase.LIVE) return fail(source, "Матч не идёт.");
        int count = 0;
        for (var player : source.getServer().getPlayerList().getPlayers()) {
            if (Engine.onRoster(player.getUUID()) && changeCoins(source, player, 100, "give") > 0) count++;
        }
        return count;
    }

    private static int changeCoins(CommandSourceStack source, ServerPlayer target, int amount, String kind) {
        var account = QuestsMod.session(target).account;
        String name = target.getGameProfile().name();
        if (account == null) return fail(source, "Кошелёк игрока " + name + " недоступен.");
        int before = account.coins();
        var next = switch (kind) {
            case "give" -> account.grant(amount);
            case "take" -> account.withCoins(before - amount);
            default -> account.withCoins(amount);
        };
        int after = next.coins();
        if (after == before) {
            return fail(source, switch (kind) {
                case "give" -> "Кошелёк игрока " + name + " уже полон (" + JournalState.COIN_LIMIT + ").";
                case "take" -> "У игрока " + name + " нет монет.";
                default -> "У игрока " + name + " уже " + before + " монет.";
            });
        }
        if (!QuestsMod.update(target, next)) return fail(source, "Не удалось сохранить монеты игрока " + name + ".");
        int diff = after - before;
        if (diff > 0) MatchRecorder.coins(target, diff, "operator", "Выдал оператор");
        String balance = "Баланс " + after + " / " + JournalState.COIN_LIMIT + ".";
        String change = diff > 0 ? "+" + diff : String.valueOf(diff);
        ok(source, "Игрок " + name + ": " + change + " монет. " + balance);
        if (source.getPlayer() != target) {
            target.sendSystemMessage(Component.literal((diff > 0 ? "Ведущий начислил тебе " : "Ведущий списал у тебя ")
                + Math.abs(diff) + " монет. " + balance).withStyle(ChatFormatting.GOLD));
        }
        return Math.abs(diff);
    }

    private static String productTitle(String id) {
        var cosmetic = Cosmetic.byId(id);
        if (cosmetic != null) return cosmetic.name;
        var service = ShopService.byId(id);
        if (service != null) return service.title;
        for (var product : ServerCatalog.products()) if (product.id().equals(id)) return product.title();
        return id;
    }

    private static CompletableFuture<Suggestions> suggestProducts(List<String> ids, SuggestionsBuilder builder) {
        String typed = builder.getRemainingLowerCase();
        for (String id : ids) {
            if (id.toLowerCase(Locale.ROOT).startsWith(typed)) builder.suggest(id, Component.literal(productTitle(id)));
        }
        return builder.buildFuture();
    }

    private static int limitShow(CommandSourceStack source, String product) {
        if (!QuestAdmin.productIds().contains(product)) return fail(source, "Нет товара «" + product + "». Подскажет Tab.");
        return info(source, Component.literal(productTitle(product)).withStyle(ChatFormatting.GOLD)
            .append(Component.literal(" · на игрока: " + limitText(QuestAdmin.purchaseLimit(product))
                + " · на весь раунд: " + limitText(QuestAdmin.roundPurchaseLimit(product))).withStyle(ChatFormatting.WHITE)));
    }

    private static String limitText(int limit) {
        return limit == 0 ? "без лимита" : String.valueOf(limit);
    }

    private static int limitSet(CommandSourceStack source, String product, int count, boolean round) {
        if (!QuestAdmin.productIds().contains(product)) return fail(source, "Нет товара «" + product + "». Подскажет Tab.");
        if (!QuestAdmin.setPurchaseLimit(product, count, round)) return fail(source, "Не удалось сохранить лимит.");
        return ok(source, productTitle(product) + " · лимит " + (round ? "на весь раунд" : "на игрока") + ": " + limitText(count));
    }

    private static int distanceShow(CommandSourceStack source, String product) {
        var item = ShopService.byId(product);
        if (!ShopTeleportRanges.supported(item)) return fail(source, "Дальность есть только у scatter, scatter_short и gather.");
        var range = QuestAdmin.shopSettings(item);
        return info(source, Component.literal(item.title).withStyle(ChatFormatting.GOLD)
            .append(Component.literal(" · телепорт от " + range.minDistance() + " до " + range.maxDistance() + " блоков"
                + (QuestAdmin.hasCustomDistance(item) ? "" : " (по умолчанию)")).withStyle(ChatFormatting.WHITE)));
    }

    private static int distanceSet(CommandSourceStack source, String product, long min, long max) {
        var item = ShopService.byId(product);
        if (!ShopTeleportRanges.supported(item)) return fail(source, "Дальность есть только у scatter, scatter_short и gather.");
        if (min > max) return fail(source, "Число «от» должно быть не больше «до».");
        if (!QuestAdmin.setShopDistance(item, min, max)) return fail(source, "Не удалось сохранить дальность.");
        return ok(source, item.title + " · телепорт от " + min + " до " + max + " блоков.");
    }

    private static int delayShow(CommandSourceStack source) {
        return info(source, Component.literal("Задержка перед телепортом: ").withStyle(ChatFormatting.GRAY)
            .append(Component.literal(QuestAdmin.teleportSeconds() + " с").withStyle(ChatFormatting.GOLD))
            .append(Component.literal(" (можно 0-" + AdminWire.MAX_TELEPORT_SECONDS + ")").withStyle(ChatFormatting.GRAY)));
    }

    private static int delaySet(CommandSourceStack source, int seconds) {
        if (!QuestAdmin.setTeleportSeconds(seconds)) return fail(source, "Не удалось сохранить задержку.");
        return ok(source, "Задержка перед телепортом: " + seconds + " с.");
    }

    private static int keepShow(CommandSourceStack source) {
        return info(source, Component.literal("История хранит матчей: ").withStyle(ChatFormatting.GRAY)
            .append(Component.literal(String.valueOf(QuestAdmin.itogiKeep())).withStyle(ChatFormatting.GOLD))
            .append(Component.literal(" (можно 1-" + QuestAdmin.MAX_ITOGI_KEEP + ")").withStyle(ChatFormatting.GRAY)));
    }

    private static int keepSet(CommandSourceStack source, int count) {
        if (!QuestAdmin.setItogiKeep(count)) return fail(source, "Не удалось сохранить настройку истории.");
        ItogiArchive.keepChanged();
        return ok(source, "История хранит матчей: " + QuestAdmin.itogiKeep() + ".");
    }

    private static int showModes(CommandSourceStack source) {
        info(source, Component.literal("Режим заданий").withStyle(ChatFormatting.GOLD)
            .append(Component.literal(" · сейчас: " + QuestsMod.ROUNDS.current().mode().label
                + " · со следующей карточки: " + QuestsMod.ROUNDS.nextMode().label).withStyle(ChatFormatting.WHITE)));
        var line = Component.literal("Выбрать: ").withStyle(ChatFormatting.GRAY);
        String[][] modes = {{"shared", QuestRounds.Mode.SHARED.label}, {"personal", QuestRounds.Mode.PERSONAL.label},
            {"same", QuestRounds.Mode.LEGACY.label}, {"team", QuestRounds.Mode.TEAM.label}};
        for (int i = 0; i < modes.length; i++) {
            if (i > 0) line.append(Component.literal(" · ").withStyle(ChatFormatting.DARK_GRAY));
            line.append(link(modes[i][0], root() + " mode " + modes[i][0], ChatFormatting.YELLOW, modes[i][1]));
        }
        return info(source, line);
    }

    private static int setMode(CommandSourceStack source, QuestRounds.Mode mode) {
        if (!QuestsMod.ROUNDS.selectMode(mode)) return fail(source, "Режим не сохранился.");
        source.sendSuccess(() -> Component.literal("Со следующей карточки режим «" + mode.label + "».")
            .withStyle(ChatFormatting.GREEN), true);
        return 1;
    }
}
