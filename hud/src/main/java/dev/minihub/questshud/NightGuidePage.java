package dev.minihub.questshud;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.cursor.CursorTypes;
import java.util.ArrayDeque;
import java.util.ArrayList;
import net.minecraft.core.registries.BuiltInRegistries;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.world.item.ItemStack;

/**
 * Справочник (prototype V.guide, without the loot chances the mod does not have): how to get the cells of the current
 * card and the item registry, with sources, recipes and uses. Left: the selected item, right: icon grids; typing filters by name.
 */
final class NightGuidePage implements NightSections.Page {
    private static final int GRID = 24, COLS = 8, BTN_Y = 300;

    /** One entry: a card tile (cell >= 0) or an item from the how-to file. */
    private record Item(String key, String itemId, String name, ItemStack stack, BingoData.Tile tile, int cell,
            BingoHowto.Entry entry, boolean closed, boolean hidden) {}

    private final NightKit.Hits hits = new NightKit.Hits();
    private final NightKit.Scroll content = new NightKit.Scroll();
    private final NightKit.Scroll grid = new NightKit.Scroll();
    private BingoData.Snapshot cachedSnap;
    private boolean cardBuilt;
    private List<Item> card = List.of();
    private List<Item> others;
    private String selectedKey;
    private static final String RECIPES = "@recipes", USES = "@uses";
    private record Visit(String key, String filter, int offset) {}
    private String wayFilter;
    private boolean pickingEffect;
    private final ArrayDeque<Visit> visited = new ArrayDeque<>();
    private boolean searchChanged;
    private final NightSearch search = new NightSearch(() -> {
        grid.offset = 0;
        searchChanged = true;
    });
    private NightWorldGuide.Tab tab = NightWorldGuide.Tab.ITEMS;
    private NightWorldGuide.Tab fromWorld;
    private record WorldVisit(NightWorldGuide.Tab tab, String id) {}
    private final ArrayDeque<WorldVisit> worldTrail = new ArrayDeque<>();
    private final NightWorldGuide world = new NightWorldGuide(this::followWorld, this::fromWorld);
    @Override public NightSearch search() { return tab == NightWorldGuide.Tab.ITEMS ? search : world.search; }

    private void openWorld(NightWorldGuide.Tab destination, String id) {
        tab = destination;
        fromWorld = null;
        if (tab == NightWorldGuide.Tab.ITEMS) search.reset();
        else world.select(tab, id);
    }

    private void followWorld(NightWorldGuide.Tab destination, String id) {
        worldTrail.push(new WorldVisit(tab, world.selected(tab)));
        openWorld(destination, id);
    }

    private void fromWorld(String id) {
        fromWorld = tab;
        tab = NightWorldGuide.Tab.ITEMS;
        search.reset();
        String key = card.stream().filter(it -> !it.hidden() && it.itemId().equals(id))
            .map(Item::key).findFirst().orElse(id);
        visited.clear();
        initSelection(key, null);
    }
    private int contentH, gridH;

    @Override public String title() { return "Справочник"; }
    @Override public String icon() { return "recipe"; }

    @Override
    public String hint(NightSections.Host host) {
        return switch (tab) {
            case ITEMS -> "Ctrl+F · поиск по названию";
            case TRADES -> "Ctrl+F · поиск жителя · Клик по товару открывает его карточку";
            case STRUCTURES -> "Ctrl+F · поиск структуры · Клик по сундуку показывает его добычу";
            case BIOMES -> "Ctrl+F · поиск биома · Клик по команде копирует её";
        };
    }

    @Override
    public void reset(NightSections.Host host) {
        tab = NightWorldGuide.Tab.ITEMS;
        fromWorld = null;
        worldTrail.clear();
        content.offset = 0;
        grid.offset = 0;
        search.reset();
        wayFilter = null;
        pickingEffect = false;
        visited.clear();
        searchChanged = false;
        cardBuilt = false;
        String focus = NightSections.takeFocusItem();
        if (focus != null && !focus.isEmpty()) {
            refresh();
            for (var list : List.of(card, others())) {
                for (var it : list) {
                    if (focus.equals(it.itemId()) || focus.equals(it.key())) {
                        selectedKey = it.key();
                        return;
                    }
                }
            }
        }
    }

    // ---- data ----

    private void refresh() {
        BingoData.Snapshot snap;
        try {
            snap = BingoBridge.snapshot();
        } catch (RuntimeException e) {
            snap = null;
        }
        if (cardBuilt && snap == cachedSnap) return;
        cachedSnap = snap;
        cardBuilt = true;
        var out = new ArrayList<Item>();
        if (snap != null && snap.teams() != null && !snap.teams().isEmpty()) {
            BingoData.Team mine = null;
            try {
                mine = snap.mine();
            } catch (RuntimeException ignored) {
                // no own team
            }
            BingoData.Team team = mine != null ? mine : snap.teams().get(0);
            if (team.tiles() != null) for (int i = 0; i < team.tiles().size(); i++) {
                var t = team.tiles().get(i);
                if (t == null) continue;
                BingoHowto.Entry entry = null;
                try {
                    entry = t.hidden() ? null : BingoCardPanel.entryFor(t);
                } catch (RuntimeException ignored) {
                    // no text for this cell
                }
                String name = t.hidden() ? "Скрытая клетка" : t.name() == null ? t.id() : t.name().getString();
                boolean closed = mine != null && mine.has(t);
                out.add(new Item("cell:" + i + ":" + t.id(), t.itemId() == null ? "" : t.itemId(), name, t.stack(), t, i, entry,
                    closed, t.hidden()));
            }
        }
        card = List.copyOf(out);
    }

    /** Catalog is ordered by the current language and rebuilt when it changes. */
    private net.minecraft.locale.Language language;
    private List<Item> others() {
        var current = net.minecraft.locale.Language.getInstance();
        if (others != null && language == current) return others;
        var out = new ArrayList<Item>();
        for (var key : BuiltInRegistries.ITEM.keySet()) {
            String id = key.toString();
            var stack = EngineSnapshot.stack(id);
            if (stack == null || stack.isEmpty()) continue;
            String name = switch (id) {
                case "minecraft:potion" -> "Зелье";
                case "minecraft:splash_potion" -> "Взрывное зелье";
                case "minecraft:lingering_potion" -> "Оседающее зелье";
                default -> stack.getHoverName().getString();
            };
            out.add(new Item(id, id, name, stack, null, -1,
                BingoHowto.byId(id), false, false));
        }
        var order = java.text.Collator.getInstance(java.util.Locale.forLanguageTag("ru"));
        out.sort(Comparator.comparing(Item::name, order).thenComparing(Item::itemId));
        language = current;
        return others = List.copyOf(out);
    }

    private List<Item> otherItems() {
        var cardItems = new java.util.HashSet<String>();
        for (var it : card) if (!it.itemId().isEmpty()) cardItems.add(it.itemId());
        var out = new ArrayList<Item>();
        for (var it : others()) if (!cardItems.contains(it.itemId())) out.add(it);
        return out;
    }

    private boolean matches(Item it) {
        String extra = switch (it.itemId()) {
            case "minecraft:splash_potion" -> " взрывное зелье слабости иглу";
            case "minecraft:brewing_stand" -> " зельеварка варочная стойка иглу";
            default -> "";
        };
        return search.matches(it.name() + " " + it.itemId() + extra);
    }

    private Item selected(List<Item> cardList, List<Item> otherList) {
        for (var it : cardList) if (it.key().equals(selectedKey)) return it;
        for (var it : otherList) if (it.key().equals(selectedKey)) return it;
        Item first = !cardList.isEmpty() ? cardList.get(0) : otherList.isEmpty() ? null : otherList.get(0);
        selectedKey = first == null ? null : first.key();
        return first;
    }

    // ---- drawing ----

    @Override
    public void extract(GuiGraphicsExtractor g, NightSections.Host host, int mx, int my, float tick) {
        hits.clear();
        Font f = host.font();
        NightKit.stripLine(g);
        tabs(g, f, mx, my);
        if (tab != NightWorldGuide.Tab.ITEMS) {
            if (!worldTrail.isEmpty()) NightAfterPages.button(g, f, hits, NightKit.DR - 64, 37, 64, 18,
                "Назад", NightShell.Style.PLAIN, true, mx, my, () -> back(host));
            world.filters(g, host, hits, tab, mx, my);
            world.draw(g, host, hits, tab, mx, my);
            return;
        }
        refresh();
        var otherAll = otherItems();
        if (card.isEmpty() && otherAll.isEmpty()) {
            NightKit.stripLine(g);
            NightKit.empty(g, f, "Справочник пуст: нет описаний предметов", 0, NightKit.BODY_Y, 566, NightKit.BOTTOM - NightKit.BODY_Y);
            return;
        }
        var cardList = new ArrayList<Item>();
        for (var it : card) if (matches(it)) cardList.add(it);
        var otherList = new ArrayList<Item>();
        for (var it : otherAll) if (matches(it)) otherList.add(it);
        var sel = selected(card, otherAll);
        if (searchChanged) {
            searchChanged = false;
            if (!search.empty() && (sel == null || !matches(sel))) {
                sel = selected(cardList, otherList);
                initSelection(sel == null ? null : sel.key(), null);
            }
        }

        drawStrip(g, f, sel, mx, my);
        NightKit.split(g);
        if (sel != null) drawContent(g, host, f, sel, mx, my);
        drawGrids(g, host, f, cardList, otherList, sel, mx, my);
        boolean onCard = sel != null && sel.cell() >= 0 && host.stage() == NightSections.Stage.MATCH;
        if (onCard) {
            final int index = sel.cell();
            NightAfterPages.button(g, f, hits, NightKit.DX, BTN_Y, NightKit.DR - NightKit.DX, 18, "Показать на карточке",
                NightShell.Style.PLAIN, true, mx, my, () -> {
                    NightSections.focusCell(index);
                    host.open(NightSections.CARD);
                });
        }
    }

    private void tabs(GuiGraphicsExtractor g, Font f, int mx, int my) {
        int x = NightKit.CX;
        for (var entry : NightWorldGuide.Tab.values()) {
            int w = f.width(entry.label) + 17;
            NightAfterPages.button(g, f, hits, x, 37, w, 18, entry.label,
                tab == entry ? NightShell.Style.PRIMARY : NightShell.Style.PLAIN, true, mx, my, () -> {
                    if (tab != entry) {
                        worldTrail.clear();
                        openWorld(entry, null);
                    }
                });
            x += w + 4;
        }
    }

    private List<String> wayTitles(Item sel) {
        var titles = new LinkedHashSet<String>();
        if (sel != null && sel.entry() != null && sel.entry().ways() != null) {
            for (var w : sel.entry().ways()) if (w != null && w.title() != null && !w.title().isBlank()) titles.add(w.title().strip());
        }
        return new ArrayList<>(titles);
    }

    private void drawStrip(GuiGraphicsExtractor g, Font f, Item sel, int mx, int my) {
        NightKit.stripLine(g);
        var titles = wayTitles(sel);
        int x = NightKit.CX, y = 59;
        var chips = new ArrayList<String>();
        chips.add("Всё");
        if (titles.size() > 1) chips.addAll(titles);
        if (sel != null && !sel.hidden()) {
            int n = NightRecipes.recipes(sel.itemId()).size();
            int used = NightRecipes.uses(sel.itemId()).size();
            if (n > 0) chips.add(1, RECIPES);
            if (used > 0) chips.add(n > 0 ? 2 : 1, USES);
        }
        if (wayFilter != null && !chips.contains(wayFilter)) wayFilter = null;
        if (sel != null && !sel.hidden()
            && (RECIPES.equals(wayFilter) || wayFilter == null && sel.entry() == null)
            && NightRecipes.recipes(sel.itemId()).stream().anyMatch(recipe -> !recipe.effect().isEmpty())) {
            NightAfterPages.button(g, f, hits, NightKit.DR - 151, 37, 78, 18, pickingEffect ? "Все рецепты" : "Эффекты",
                NightShell.Style.PLAIN, true, mx, my, () -> {
                    pickingEffect = !pickingEffect;
                    content.offset = 0;
                });
        }
        boolean back = !visited.isEmpty() || fromWorld != null;
        int limit = back ? NightKit.DR - 70 : NightKit.DR;
        if (back) NightAfterPages.button(g, f, hits, NightKit.DR - 64, 37, 64, 18, "Назад",
            NightShell.Style.PLAIN, true, mx, my, () -> back(null));
        int moreW = NightKit.chipWidth(f, "…");
        for (int i = 0; i < chips.size(); i++) {
            String c = chips.get(i);
            String label = RECIPES.equals(c) ? "Рецепты" : USES.equals(c) ? "Использование" : c;
            int w = NightKit.chipWidth(f, label);
            boolean last = i == chips.size() - 1;
            if (x + w + (last ? 0 : 4 + moreW) > limit) {
                // no room for the rest: one "…" chip steps through the hidden ways (gold while a hidden one is on)
                var hidden = chips.subList(i, chips.size());
                boolean hiddenOn = wayFilter != null && hidden.contains(wayFilter);
                int at = hiddenOn ? hidden.indexOf(wayFilter) : -1;
                String next = at + 1 < hidden.size() ? hidden.get(at + 1) : null;
                NightKit.chip(g, f, x, y, "…", hiddenOn, NightAfterPages.over(mx, my, x, y, moreW, 13));
                hits.add(x, y, moreW, 13, () -> {
                    wayFilter = next;
                    pickingEffect = false;
                    content.offset = 0;
                });
                break;
            }
            boolean on = "Всё".equals(c) ? wayFilter == null : c.equals(wayFilter);
            NightKit.chip(g, f, x, y, label, on, NightAfterPages.over(mx, my, x, y, w, 13));
            hits.add(x, y, w, 13, () -> {
                wayFilter = "Всё".equals(c) ? null : c;
                pickingEffect = false;
                content.offset = 0;
            });
            x += w + 4;
        }
    }

    private void drawContent(GuiGraphicsExtractor g, NightSections.Host host, Font f, Item sel, int mx, int my) {
        int top = NightKit.BODY_Y + 2, bottom = NightKit.BOTTOM - 2;
        int x = NightKit.CX, w = NightKit.CR - NightKit.CX;
        g.enableScissor(x - 2, top, NightKit.CR + 4, bottom);
        int y = top + 6 - content.offset;
        int y0 = y;
        NightKit.iconBox(g, x, y, 36);
        if (!sel.hidden()) NightAfterPages.item(g, sel.stack(), x + 2, y + 2, 32);
        NightKit.title(g, f, sel.name(), x + 44, y + 8, w - 44, NightShell.INK);
        String status = sel.cell() < 0 ? "нет на карточке" : sel.closed() ? "на карточке · закрыта вами" : "на карточке";
        NightKit.small(g, f, status, x + 44, y + 21, w - 44, sel.closed() ? NightShell.MINT : NightShell.MUTED);
        y += 44;
        var e = sel.entry();
        if (sel.hidden()) {
            y = box(g, f, "Скрытая клетка", "Клетка откроется, когда кто-то найдёт её предмет.", x, y, w) + 8;
        } else if (RECIPES.equals(wayFilter) || e == null && wayFilter == null && !NightRecipes.recipes(sel.itemId()).isEmpty()) {
            y = recipe(g, host, f, sel, x, y, w, top, bottom, mx, my);
        } else if (USES.equals(wayFilter)) {
            y = uses(g, host, f, sel, x, y, w, top, bottom, mx, my);
        } else if (e == null) {
            y = box(g, f, "Как сделать", "Для этого предмета пока нет подсказки или рецепта в справочнике.", x, y, w) + 8;
        } else {
            var ways = e.ways() == null ? List.<BingoHowto.Way>of() : e.ways();
            boolean goal = e.goal() != null && !e.goal().isBlank();
            String best = goal ? e.goal() : ways.isEmpty() || ways.get(0) == null ? "" : ways.get(0).text();
            if (best != null && !best.isBlank() && wayFilter == null) y = box(g, f, goal ? "Что нужно" : firstTitle(ways.getFirst()), best, x, y, w) + 8;
            for (int i = 0; i < ways.size(); i++) {
                var way = ways.get(i);
                if (way == null || way.text() == null || way.text().isBlank()) continue;
                if (!goal && i == 0 && wayFilter == null) continue; // already shown as "Проще всего"
                String title = way.title() == null || way.title().isBlank() ? "Способ" : way.title().strip();
                if (wayFilter != null && !wayFilter.equals(title)) continue;
                NightShell.heading(g, f, title, x, y, NightShell.MUTED);
                y += 12;
                y = NightKit.wrap(g, f, way.text(), x, y, w, NightShell.INK, 0) + 8;
            }
            if (wayFilter == null && e.tip() != null && !e.tip().isBlank()) {
                y = NightKit.wrap(g, f, "Совет: " + e.tip(), x, y, w, NightShell.GOLD, 0) + 6;
            }
        }
        g.disableScissor();
        contentH = y - y0 + 6;
        content.clamp(contentH, bottom - top);
        NightAfterPages.scrollBar(g, NightKit.CR + 4, top, bottom - top, contentH, bottom - top, content.offset);
    }

    private static String firstTitle(BingoHowto.Way way) {
        return way.title() == null || way.title().isBlank() ? "Способ получения" : way.title();
    }

    private void initSelection(String key, String filter) {
        selectedKey = key;
        wayFilter = filter;
        pickingEffect = false;
        content.offset = 0;
    }

    private void follow(Item from, String id, String filter) {
        visited.push(new Visit(from.key(), wayFilter, content.offset));
        String key = card.stream().filter(it -> !it.hidden() && it.itemId().equals(id))
            .map(Item::key).findFirst().orElse(id);
        initSelection(key, filter);
    }

    @Override public boolean back(NightSections.Host host) {
        if (tab != NightWorldGuide.Tab.ITEMS) {
            var previous = worldTrail.pollFirst();
            if (previous != null) openWorld(previous.tab(), previous.id());
            else openWorld(NightWorldGuide.Tab.ITEMS, null);
            return true;
        }
        if (pickingEffect) {
            pickingEffect = false;
            content.offset = 0;
            return true;
        }
        if (visited.isEmpty() && fromWorld != null) {
            tab = fromWorld;
            fromWorld = null;
            return true;
        }
        if (visited.isEmpty()) return false;
        var prev = visited.pop();
        initSelection(prev.key(), prev.filter());
        content.offset = prev.offset();
        return true;
    }

    private static final int RECIPE_GAP = 7, SLOT_STEP = 22;
    private static int recipeRows(NightRecipes.Recipe recipe) {
        return Math.max(1, (recipe.slots().size() + 2) / 3);
    }

    private static int recipeHeight(NightRecipes.Recipe recipe) {
        return Math.max(66, 29 + SLOT_STEP * recipeRows(recipe));
    }

    private static int recipeOffset(List<NightRecipes.Recipe> recipes, int index) {
        int offset = 0;
        for (int i = 0; i < index; i++) offset += recipeHeight(recipes.get(i)) + RECIPE_GAP;
        return offset;
    }

    private int recipe(GuiGraphicsExtractor g, NightSections.Host host, Font f, Item sel, int x, int y, int w,
            int top, int bottom, int mx, int my) {
        var list = NightRecipes.recipes(sel.itemId());
        if (list.isEmpty()) return y;
        if (pickingEffect) return effects(g, f, sel, list, x, y, w, top, bottom, mx, my);
        for (int i = 0; i < list.size(); i++) {
            var r = list.get(i);
            int h = recipeHeight(r);
            if (y + h > top && y < bottom) drawRecipe(g, host, f, sel, r, i + 1, list.size(), x, y, w, h, top, bottom, mx, my);
            y += h + RECIPE_GAP;
        }
        return y;
    }

    private void drawRecipe(GuiGraphicsExtractor g, NightSections.Host host, Font f, Item sel, NightRecipes.Recipe recipe,
            int n, int total, int x, int y, int w, int h, int top, int bottom, int mx, int my) {
        NightKit.card(g, x, y, w, h, NightShell.RAISE);
        NightShell.heading(g, f, "Рецепт " + n + " / " + total, x + 7, y + 6, NightShell.GOLD);

        int rows = recipeRows(recipe), gridTop = y + 21, gridWidth = Math.min(3, recipe.slots().size()) * SLOT_STEP;
        for (int i = 0; i < rows * 3; i++) {
            if (i >= recipe.slots().size() && rows == 1) continue;
            int dx = x + 7 + i % 3 * SLOT_STEP, dy = gridTop + i / 3 * SLOT_STEP;
            var options = i < recipe.slots().size() ? recipe.slots().get(i) : List.<String>of();
            boolean over = !options.isEmpty() && hit(mx, my, dx, dy, 21, 21, top, bottom);
            NightKit.well(g, dx, dy, 21, 21, over);
            if (options.isEmpty()) continue;
            String ingredient = options.get((int) (System.currentTimeMillis() / 1700 % options.size()));
            String id = NightRecipes.id(ingredient);
            NightKit.item(g, id, dx + 2, dy + 2, 16);
            if (options.size() > 1) g.text(f, "+", dx + 13, dy + 11, NightShell.MUTED, false);
            if (over) host.tooltip(NightRecipes.name(ingredient) + (options.size() > 1 ? " · варианты " + options.size() : ""));
            if (!id.equals(sel.itemId())) recipeLink(g, sel, id, dx, dy, 21, 21, top, bottom, over);
        }

        int center = x + 154;
        String resultLabel = "Результат";
        NightShell.heading(g, f, resultLabel, center - f.width(resultLabel) / 2, y + 6, NightShell.MUTED);
        int iconY = y + (h - 28) / 2 - 3;
        g.text(f, "→", x + Math.max(86, gridWidth + 18), iconY + 9, NightShell.MUTED, false);
        NightKit.well(g, center - 18, iconY, 36, 27, false);
        NightKit.item(g, sel.itemId(), center - 13, iconY + 3, 20);
        String count = "×" + recipe.count();
        g.text(f, count, center + 15 - f.width(count), iconY + 16, NightShell.MINT, true);
        String result = recipe.effect().isEmpty() ? sel.name() : NightRecipes.name(sel.itemId() + "@" + recipe.effect());
        int textX = x + 94, textWidth = 135;
        var lines = NightKit.lines(f, result, textWidth);
        for (int i = 0; i < Math.min(2, lines.size()) && iconY + 30 + i * 10 < y + h - 4; i++) {
            String line = lines.get(i);
            int tw = f.width(line);
            NightKit.cut(g, f, line, textX + Math.max(0, (textWidth - tw) / 2), iconY + 30 + i * 10, textWidth, NightShell.INK);
        }

        int stationX = x + w - 76;
        NightShell.heading(g, f, "Где сделать", stationX + 1, y + 6, NightShell.MUTED);
        boolean stationHover = hit(mx, my, stationX + 21, iconY, 30, 27, top, bottom);
        NightKit.well(g, stationX + 21, iconY, 30, 27, stationHover);
        NightKit.item(g, recipe.stationItem(), stationX + 26, iconY + 3, 20);
        var stationLines = NightKit.lines(f, recipe.station(), 71);
        for (int i = 0; i < Math.min(2, stationLines.size()); i++) {
            String line = stationLines.get(i);
            g.text(f, line, stationX + 36 - f.width(line) / 2, iconY + 30 + 9 * i, NightShell.INK, false);
        }
        if (stationHover) host.tooltip(recipe.station() + " · " + recipe.instruction());
        if (!recipe.stationItem().equals(sel.itemId()))
            recipeLink(g, sel, recipe.stationItem(), stationX + 21, iconY, 30, 27, top, bottom, stationHover);
    }

    private static boolean hit(int mx, int my, int x, int y, int w, int h, int top, int bottom) {
        return my >= top && my < bottom && NightAfterPages.over(mx, my, x, y, w, h);
    }

    private void recipeLink(GuiGraphicsExtractor g, Item from, String id, int x, int y, int w, int h, int top, int bottom, boolean hover) {
        int start = Math.max(y, top), height = Math.min(y + h, bottom) - start;
        if (height > 0) hits.add(x, start, w, height, () -> follow(from, id, null));
        if (hover) g.requestCursor(CursorTypes.POINTING_HAND);
    }

    private int effects(GuiGraphicsExtractor g, Font f, Item sel, List<NightRecipes.Recipe> recipes, int x, int y, int w,
            int top, int bottom, int mx, int my) {
        var entries = new java.util.TreeMap<String, Integer>(java.text.Collator.getInstance(java.util.Locale.forLanguageTag("ru")));
        for (int i = 0; i < recipes.size(); i++) {
            var rule = recipes.get(i);
            if (!rule.effect().isEmpty()) entries.putIfAbsent(NightRecipes.name(sel.itemId() + "@" + rule.effect()), i);
        }
        for (var entry : entries.entrySet()) {
            if (y + 21 > top && y < bottom) {
                int hy = Math.max(y, top), hh = Math.min(y + 21, bottom) - hy;
                boolean hover = NightAfterPages.over(mx, my, x, hy, w, hh);
                NightKit.well(g, x, y, w, 21, hover);
                NightKit.cut(g, f, entry.getKey(), x + 7, y + 7, w - 14, NightShell.INK);
                hits.add(x, hy, w, hh, () -> {
                    pickingEffect = false;
                    content.offset = recipeOffset(recipes, entry.getValue());
                });
                if (hover) g.requestCursor(CursorTypes.POINTING_HAND);
            }
            y += 23;
        }
        return y;
    }

    private int uses(GuiGraphicsExtractor g, NightSections.Host host, Font f, Item sel, int x, int y, int w,
            int top, int bottom, int mx, int my) {
        var results = NightRecipes.uses(sel.itemId()).stream().sorted(Comparator.comparing(NightRecipes::name)).toList();
        y = NightKit.wrap(g, f, "Можно сделать · " + results.size(), x, y, w, NightShell.GOLD, 1) + 6;
        for (String id : results) {
            if (y + 21 > top && y < bottom) {
                int hy = Math.max(y, top), hh = Math.min(y + 21, bottom) - hy;
                boolean hover = NightAfterPages.over(mx, my, x, hy, w, hh);
                NightKit.well(g, x, y, w, 21, hover);
                NightKit.item(g, id, x + 4, y + 3, 15);
                NightKit.cut(g, f, NightRecipes.name(id), x + 25, y + 7, w - 30, NightShell.INK);
                hits.add(x, hy, w, hh, () -> {
                    follow(sel, id, RECIPES);
                    var list = NightRecipes.recipes(id);
                    for (int i = 0; i < list.size(); i++) {
                        if (list.get(i).slots().stream().flatMap(List::stream).map(NightRecipes::id).anyMatch(sel.itemId()::equals)) {
                            content.offset = recipeOffset(list, i);
                            break;
                        }
                    }
                });
                if (hover) {
                    host.tooltip("Открыть рецепт");
                    g.requestCursor(CursorTypes.POINTING_HAND);
                }
            }
            y += 23;
        }
        return y;
    }

    @Override public boolean key(NightSections.Host host, net.minecraft.client.input.KeyEvent event) {
        return event.key() == InputConstants.KEY_ESCAPE && back(host);
    }

    /** Rules-like card: gold bold title and wrapped ink text; returns the bottom y. */
    private static int box(GuiGraphicsExtractor g, Font f, String title, String text, int x, int y, int w) {
        var lines = NightKit.lines(f, text, w - 16);
        int h = 8 + 10 + 4 + lines.size() * 10 + 6;
        NightKit.card(g, x, y, w, h, NightShell.RAISE);
        NightKit.title(g, f, title, x + 8, y + 8, w - 16, NightShell.GOLD);
        for (int i = 0; i < lines.size(); i++) g.text(f, lines.get(i), x + 8, y + 22 + i * 10, NightShell.INK, false);
        return y + h;
    }

    private void drawGrids(GuiGraphicsExtractor g, NightSections.Host host, Font f, List<Item> cardList, List<Item> otherList,
            Item sel, int mx, int my) {
        boolean button = sel != null && sel.cell() >= 0 && host.stage() == NightSections.Stage.MATCH;
        int top = NightKit.BODY_Y + 2, bottom = button ? BTN_Y - 4 : NightKit.BOTTOM - 2;
        int x0 = NightKit.DX;
        g.enableScissor(x0 - 2, top, NightKit.DR + 6, bottom);
        int y = top + 6 - grid.offset;
        int y0 = y;
        if (cardList.isEmpty() && otherList.isEmpty()) {
            NightKit.small(g, f, "Ничего не найдено", x0, y, NightKit.DR - x0, NightShell.MUTED);
            y += 12;
        }
        if (!cardList.isEmpty()) {
            NightShell.heading(g, f, "На карточке", x0, y, NightShell.MUTED);
            y += 12;
            y = icons(g, host, cardList, sel, x0, y, top, bottom, mx, my) + 8;
        }
        if (!otherList.isEmpty()) {
            NightShell.heading(g, f, "Другие предметы", x0, y, NightShell.MUTED);
            y += 12;
            y = icons(g, host, otherList, sel, x0, y, top, bottom, mx, my) + 4;
        }
        g.disableScissor();
        gridH = y - y0 + 4;
        grid.clamp(gridH, bottom - top);
        NightAfterPages.scrollBar(g, NightKit.DR + 4, top, bottom - top, gridH, bottom - top, grid.offset);
    }

    private int icons(GuiGraphicsExtractor g, NightSections.Host host, List<Item> list, Item sel, int x0, int y, int top, int bottom,
            int mx, int my) {
        int cols = search.empty() ? COLS : 1;
        int cellWidth = cols == 1 ? NightKit.DR - NightKit.DX : GRID - 1;
        for (int i = 0; i < list.size(); i++) {
            var it = list.get(i);
            int x = x0 + (i % cols) * GRID;
            int ty = y + (i / cols) * GRID;
            if (ty + GRID < top || ty > bottom) continue;
            boolean hover = my >= top && my < bottom && NightAfterPages.over(mx, my, x, ty, cellWidth, GRID - 1);
            NightKit.tile(g, x, ty, GRID - 1, GRID - 1, sel != null && it.key().equals(sel.key()), hover, false);
            if (it.closed()) g.fill(x + 2, ty + 2, x + GRID - 3, ty + GRID - 3, 0x334ADE80);
            if (!it.hidden()) NightAfterPages.item(g, it.stack(), x + 4, ty + 4, 15);
            else g.text(host.font(), "?", x + 9, ty + 8, NightShell.MUTED, false);
            if (it.entry() == null && NightRecipes.recipes(it.itemId()).isEmpty()) NightKit.dim(g, x + 2, ty + 2, GRID - 5, GRID - 5);
            if (cols == 1) NightKit.cut(g, host.font(), it.name(), x + GRID + 2, ty + 8, cellWidth - GRID - 6, NightShell.INK);
            if (hover) host.tooltip(it.name());
            final String key = it.key();
            int hy = Math.max(ty, top), hh = Math.min(ty + GRID - 1, bottom) - hy;
            if (hh > 0) hits.add(x, hy, cellWidth, hh, () -> {
                visited.clear();
                initSelection(key, null);
            });
        }
        return y + ((list.size() + cols - 1) / cols) * GRID;
    }

    // ---- input ----

    @Override
    public boolean click(NightSections.Host host, double mx, double my, int button) {
        return button == InputConstants.MOUSE_BUTTON_LEFT && hits.click(mx, my);
    }

    @Override
    public boolean scroll(NightSections.Host host, double mx, double my, double amount) {
        if (tab != NightWorldGuide.Tab.ITEMS) return world.scroll(mx, my, amount);
        if (my < NightKit.BODY_Y) return false;
        int view = NightKit.BOTTOM - NightKit.BODY_Y - 4;
        if (mx >= NightKit.SPLIT) return grid.wheel(amount, GRID, gridH, view);
        return content.wheel(amount, 20, contentH, view);
    }

}
