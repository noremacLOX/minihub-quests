package dev.minihub.quests.engine;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.item.component.TooltipDisplay;

/**
 * The bingo card as a read-only 6x9 chest for players without the client mod: the 5x5 card sits in columns 3-7 of rows 1-5,
 * the standings in the left column, the clock in the corner. Every click is swallowed (see {@link #clicked}); the contents
 * are rebuilt by {@link PlainDisplay} whenever the engine view changes.
 */
final class CardMenu extends ChestMenu {
    private static final int ROWS = 6, SIZE = ROWS * 9, FIRST_COLUMN = 2, GRID = 5;
    private static final int[] TEAM_SLOTS = {0, 9, 18, 27, 36, 45, 1, 10};
    private static final int CLOCK = 8, LEGEND = 53;
    private static final int MEMBERS = 8;
    private final SimpleContainer icons;
    private MatchView shown;

    private CardMenu(int id, ServerPlayer player, SimpleContainer icons) {
        super(MenuType.GENERIC_9x6, id, player.getInventory(), icons, ROWS);
        this.icons = icons;
        refresh(player, Engine.view());
    }

    static boolean open(ServerPlayer player) {
        var view = Engine.view();
        if (view.cells().isEmpty()) {
            player.sendSystemMessage(Component.literal("Карта появится, когда начнётся матч.").withStyle(ChatFormatting.YELLOW));
            return false;
        }
        return player.openMenu(new SimpleMenuProvider((id, inventory, owner) -> new CardMenu(id, player, new SimpleContainer(SIZE)),
            Component.literal("Бинго · " + view.goal()))).isPresent();
    }

    boolean stale(MatchView view) { return view != shown; }

    void refresh(ServerPlayer player, MatchView view) {
        shown = view;
        var mine = view.teamOf(player.getUUID());
        String mineKey = mine == null ? "" : mine.key();
        var slots = new ItemStack[SIZE];
        Arrays.fill(slots, ItemStack.EMPTY);
        var filler = filler();
        for (int slot = 0; slot < SIZE; slot++) slots[slot] = filler;
        for (var cell : view.cells()) {
            int row = cell.index() / GRID, column = cell.index() % GRID;
            if (row < GRID) slots[row * 9 + FIRST_COLUMN + column] = cellStack(view, cell, mineKey);
        }
        var standings = new ArrayList<>(view.teams());
        standings.sort((a, b) -> {
            if (a.place() != b.place() && a.place() > 0 && b.place() > 0) return Integer.compare(a.place(), b.place());
            return Engine.standings().compare(a, b);
        });
        for (int i = 0; i < Math.min(TEAM_SLOTS.length, standings.size()); i++) {
            slots[TEAM_SLOTS[i]] = teamStack(standings.get(i), i + 1, mineKey, view.phase() == Engine.Phase.OVER);
        }
        slots[CLOCK] = clockStack(view);
        slots[LEGEND] = legendStack(view, mine != null);
        for (int i = 0; i < SIZE; i++) {
            if (!ItemStack.matches(icons.getItem(i), slots[i])) icons.setItem(i, slots[i]);
        }
    }

    private static ItemStack cellStack(MatchView view, MatchView.CellView cell, String mineKey) {
        if (Engine.hidden(cell)) {
            var paper = new ItemStack(Items.PAPER);
            paper.set(DataComponents.CUSTOM_NAME, Component.literal("Скрытая клетка"));
            return paper;
        }
        boolean done = !mineKey.isEmpty() && cell.capturedBy(mineKey);
        boolean closed = !done && view.lockout() && !cell.lockedBy().isEmpty();
        var stack = Engine.cellIcon(cell);
        if (cell.kind().task()) stack.setCount(1);
        ChatFormatting colour = done ? ChatFormatting.GREEN : closed ? ChatFormatting.RED : ChatFormatting.WHITE;
        var name = Component.empty();
        if (done) name.append("✓ ");
        name.append(Engine.cellName(cell));
        stack.set(DataComponents.CUSTOM_NAME, name.withStyle(colour).withStyle(style -> style.withItalic(false)));
        var lore = new ArrayList<Component>();
        todo(cell, lore);
        lore.add(Component.empty());
        if (cell.captured().isEmpty()) {
            lore.add(line("Пока никто не закрыл", ChatFormatting.DARK_GRAY));
        } else {
            var teams = Component.empty().append(line("Закрыли: ", ChatFormatting.GRAY));
            for (int i = 0; i < cell.captured().size(); i++) {
                if (i > 0) teams.append(line(", ", ChatFormatting.GRAY));
                teams.append(teamName(view, cell.captured().get(i)));
            }
            lore.add(teams);
        }
        if (done) {
            var line = Component.empty().append(line("Закрыто твоей командой", ChatFormatting.GREEN).withStyle(ChatFormatting.BOLD));
            String who = capturer(view, cell, mineKey);
            if (!who.isEmpty()) line.append(line(" (" + who + ")", ChatFormatting.GRAY));
            lore.add(line);
            stack.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
        } else if (closed) {
            lore.add(Component.empty().append(line("Закрыто командой ", ChatFormatting.RED)).append(teamName(view, cell.lockedBy()))
                .append(line(" - вам недоступно", ChatFormatting.RED)));
        }
        stack.set(DataComponents.LORE, new ItemLore(lore));
        stack.set(DataComponents.TOOLTIP_DISPLAY, quiet());
        return stack;
    }

    /** What the cell asks for: the cell's own hint, else a description derived from its kind. */
    private static void todo(MatchView.CellView cell, List<Component> lore) {
        if (!cell.lore().isBlank()) {
            lore.add(line(cell.lore(), ChatFormatting.GRAY));
        } else if (cell.kind() == CellPool.Kind.ITEM) {
            lore.add(line(cell.count() > 1 ? "Нужно " + cell.count() + " шт. сразу у одного игрока команды"
                : "Предмет должен лежать в инвентаре игрока команды", ChatFormatting.GRAY));
        } else if (cell.kind() == CellPool.Kind.ANY_OF) {
            var names = Component.empty().append(line("Подойдёт любой из: ", ChatFormatting.GRAY));
            int shownItems = Math.min(4, cell.items().size());
            for (int i = 0; i < shownItems; i++) {
                if (i > 0) names.append(line(", ", ChatFormatting.GRAY));
                names.append(itemName(cell.items().get(i)).copy().withStyle(ChatFormatting.GRAY));
            }
            if (cell.items().size() > shownItems) names.append(line(" и ещё " + (cell.items().size() - shownItems), ChatFormatting.GRAY));
            lore.add(names);
            if (cell.count() > 1) lore.add(line("Нужно " + cell.count() + " шт. сразу у одного игрока", ChatFormatting.GRAY));
        } else {
            lore.add(line("Выполни задание, и клетка закроется", ChatFormatting.GRAY));
        }
        if (cell.kind().task()) lore.add(line("Считается с начала матча", ChatFormatting.DARK_GRAY));
    }

    private static ItemStack teamStack(MatchView.TeamView team, int rank, String mineKey, boolean over) {
        boolean mine = team.key().equals(mineKey);
        var stack = new ItemStack(item(team.key() + "_wool", Items.PAPER));
        var title = Component.literal(rank + ". " + team.name()).withColor(team.rgb());
        if (over && team.place() == 1) title.append(Component.literal(" - победа").withStyle(ChatFormatting.GOLD));
        stack.set(DataComponents.CUSTOM_NAME, title.withStyle(style -> style.withItalic(false)));
        var lore = new ArrayList<Component>();
        lore.add(line("Линий: " + team.lines() + " · клеток: " + team.cells(), ChatFormatting.WHITE));
        for (int i = 0; i < Math.min(MEMBERS, team.memberNames().size()); i++) {
            lore.add(line(team.memberNames().get(i), ChatFormatting.GRAY));
        }
        if (team.memberNames().size() > MEMBERS) {
            lore.add(line("и ещё " + (team.memberNames().size() - MEMBERS), ChatFormatting.DARK_GRAY));
        }
        if (mine) {
            lore.add(Component.empty());
            lore.add(line("Твоя команда", ChatFormatting.GREEN));
            stack.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
        }
        stack.set(DataComponents.LORE, new ItemLore(lore));
        stack.set(DataComponents.TOOLTIP_DISPLAY, quiet());
        return stack;
    }

    private static ItemStack clockStack(MatchView view) {
        var stack = new ItemStack(Items.CLOCK);
        String title = switch (view.phase()) {
            case COUNTDOWN -> "Старт через " + view.phaseSecondsLeft() + " с";
            case OVER -> "Матч окончен";
            case LIVE -> view.remainingSec() >= 0 ? "Осталось " + PlainDisplay.clock(view.remainingSec())
                : "Идёт матч " + PlainDisplay.clock(view.elapsedSec());
            default -> "Подготовка к матчу";
        };
        stack.set(DataComponents.CUSTOM_NAME, line(title, ChatFormatting.GOLD));
        var lore = new ArrayList<Component>();
        lore.add(line("Цель: " + view.goal(), ChatFormatting.WHITE));
        if (view.lockout()) lore.add(line("Локаут: клетку берёт только первая команда", ChatFormatting.GRAY));
        if (view.phase() == Engine.Phase.LIVE && view.remainingSec() >= 0) {
            lore.add(line("Прошло " + PlainDisplay.clock(view.elapsedSec()), ChatFormatting.GRAY));
        }
        if (view.phase() == Engine.Phase.OVER && !view.winner().isEmpty()) {
            lore.add(Component.empty().append(line("Победили: ", ChatFormatting.GRAY)).append(teamName(view, view.winner())));
        }
        stack.set(DataComponents.LORE, new ItemLore(lore));
        stack.set(DataComponents.TOOLTIP_DISPLAY, quiet());
        return stack;
    }

    private static ItemStack legendStack(MatchView view, boolean inTeam) {
        var stack = new ItemStack(Items.PAPER);
        stack.set(DataComponents.CUSTOM_NAME, line("Как читать карту", ChatFormatting.AQUA));
        var lore = new ArrayList<Component>();
        lore.add(line(inTeam ? "Светятся клетки, закрытые твоей командой" : "Ты не в команде, клетки не светятся", ChatFormatting.GRAY));
        lore.add(line("В описании клетки видно, кто её уже закрыл", ChatFormatting.GRAY));
        lore.add(line("Карта обновляется сама, команда " + dev.minihub.quests.BingoCommands.root() + " card откроет её снова",
            ChatFormatting.GRAY));
        stack.set(DataComponents.LORE, new ItemLore(lore));
        stack.set(DataComponents.TOOLTIP_DISPLAY, quiet());
        return stack;
    }

    private static ItemStack filler() {
        var stack = new ItemStack(item("gray_stained_glass_pane", Items.PAPER));
        stack.set(DataComponents.TOOLTIP_DISPLAY, new TooltipDisplay(true, new LinkedHashSet<>()));
        return stack;
    }

    /** Hides the vanilla tooltip noise (attack damage, disc names, enchantments) so only our lines show. */
    private static TooltipDisplay quiet() {
        var hidden = new LinkedHashSet<DataComponentType<?>>();
        hidden.add(DataComponents.ATTRIBUTE_MODIFIERS);
        hidden.add(DataComponents.JUKEBOX_PLAYABLE);
        hidden.add(DataComponents.STORED_ENCHANTMENTS);
        hidden.add(DataComponents.ENCHANTMENTS);
        hidden.add(DataComponents.POTION_CONTENTS);
        hidden.add(DataComponents.TRIM);
        return new TooltipDisplay(false, hidden);
    }

    private static MutableComponent teamName(MatchView view, String key) {
        var team = view.team(key);
        return team == null ? Component.literal(key).withStyle(ChatFormatting.GRAY) : Component.literal(team.name()).withColor(team.rgb());
    }

    private static String capturer(MatchView view, MatchView.CellView cell, String teamKey) {
        UUID id = cell.capturers().get(teamKey);
        var team = view.team(teamKey);
        if (id == null || team == null) return "";
        int at = team.members().indexOf(id);
        return at < 0 || at >= team.memberNames().size() ? "" : team.memberNames().get(at);
    }

    private static Component itemName(String id) {
        var key = Identifier.tryParse(id);
        return key != null && BuiltInRegistries.ITEM.containsKey(key) ? new ItemStack(BuiltInRegistries.ITEM.getValue(key)).getHoverName()
            : Component.literal(id);
    }

    private static Item item(String id, Item fallback) {
        var key = Identifier.tryParse("minecraft:" + (id.startsWith("aqua") ? "light_blue" + id.substring(4) : id));
        return key != null && BuiltInRegistries.ITEM.containsKey(key) ? BuiltInRegistries.ITEM.getValue(key) : fallback;
    }

    static MutableComponent line(String message, ChatFormatting colour) {
        return Component.literal(message).withStyle(colour).withStyle(style -> style.withItalic(false));
    }

    /** Read-only: every click, drag, shift-click, number key, drop and middle click is dropped and the client is resynced. */
    @Override
    public void clicked(int slot, int button, ContainerInput input, Player owner) {
        if (owner instanceof ServerPlayer) sendAllDataToRemote();
    }

    @Override
    public ItemStack quickMoveStack(Player player, int slot) {
        return ItemStack.EMPTY;
    }
}
