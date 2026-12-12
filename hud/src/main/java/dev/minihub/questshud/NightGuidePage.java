package dev.minihub.questshud;

import com.mojang.blaze3d.platform.InputConstants;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.world.item.ItemStack;

/**
 * Справочник (prototype V.guide, without the loot chances the mod does not have): how to get the cells of the current
 * card and every other item that has a how-to text. Left: the selected item, right: icon grids; typing filters by name.
 */
final class NightGuidePage implements NightSections.Page {
    private static final int GRID = 24, COLS = 8, BTN_Y = 300, SEARCH_W = 150;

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
    private String wayFilter;
    private String query = "";
    private int contentH, gridH;

    @Override public String title() { return "Справочник"; }
    @Override public String icon() { return "recipe"; }

    @Override
    public String hint(NightSections.Host host) {
        return "Печатай название, чтобы найти · Backspace стирает";
    }

    @Override
    public void reset(NightSections.Host host) {
        content.offset = 0;
        grid.offset = 0;
        query = "";
        wayFilter = null;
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

    /** Every how-to entry whose id is an item (built once; the file does not change at runtime). */
    private List<Item> others() {
        if (others != null) return others;
        var out = new ArrayList<Item>();
        var seen = new LinkedHashSet<String>();
        try {
            for (String id : BingoHowto.ids()) {
                if (id == null || id.isEmpty()) continue;
                String full = id.contains(":") ? id : "minecraft:" + id;
                if (!seen.add(full)) continue;
                ItemStack stack = EngineSnapshot.stack(full);
                if (stack == null || stack.isEmpty()) continue;
                var entry = BingoHowto.byId(id);
                if (entry == null) continue;
                out.add(new Item(full, full, stack.getHoverName().getString(), stack, null, -1, entry, false, false));
            }
        } catch (RuntimeException ignored) {
            // registries not ready: try again next frame
            return List.of();
        }
        out.sort(Comparator.comparing(Item::name, String.CASE_INSENSITIVE_ORDER));
        others = List.copyOf(out);
        return others;
    }

    private List<Item> otherItems() {
        var cardItems = new java.util.HashSet<String>();
        for (var it : card) if (!it.itemId().isEmpty()) cardItems.add(it.itemId());
        var out = new ArrayList<Item>();
        for (var it : others()) if (!cardItems.contains(it.itemId())) out.add(it);
        return out;
    }

    private boolean matches(Item it) {
        return query.isEmpty() || it.name().toLowerCase(Locale.ROOT).contains(query.toLowerCase(Locale.ROOT));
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

        drawStrip(g, f, sel, mx, my);
        NightKit.split(g);
        if (sel != null) drawContent(g, f, sel);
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
        if (wayFilter != null && !titles.contains(wayFilter)) wayFilter = null;
        int x = NightKit.CX, y = 49;
        var chips = new ArrayList<String>();
        chips.add("Всё");
        if (titles.size() > 1) chips.addAll(titles);
        int limit = NightKit.DR - SEARCH_W - 8;
        int moreW = NightKit.chipWidth(f, "…");
        for (int i = 0; i < chips.size(); i++) {
            String c = chips.get(i);
            int w = NightKit.chipWidth(f, c);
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
                    content.offset = 0;
                });
                break;
            }
            boolean on = "Всё".equals(c) ? wayFilter == null : c.equals(wayFilter);
            NightKit.chip(g, f, x, y, c, on, NightAfterPages.over(mx, my, x, y, w, 13));
            hits.add(x, y, w, 13, () -> {
                wayFilter = "Всё".equals(c) ? null : c;
                content.offset = 0;
            });
            x += w + 4;
        }
        // search well (prototype .search): typing anywhere fills it, gold ring while a query is set
        int sx = NightKit.DR - SEARCH_W, sy = y - 1;
        NightKit.well(g, sx, sy, SEARCH_W, 15, !query.isEmpty());
        if (query.isEmpty()) NightKit.small(g, f, "Печатай название, чтобы найти", sx + 5, sy + 5, SEARCH_W - 10, NightShell.MUTED);
        else {
            String shown = query + "_";
            int room = SEARCH_W - 10;
            while (f.width(shown) > room && shown.length() > 2) shown = shown.substring(1);
            g.text(f, shown, sx + 5, sy + 4, NightShell.INK, false);
        }
    }

    private void drawContent(GuiGraphicsExtractor g, Font f, Item sel) {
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
        } else if (e == null) {
            y = box(g, f, "Как сделать", "Описания для этого предмета нет.", x, y, w) + 8;
        } else {
            var ways = e.ways() == null ? List.<BingoHowto.Way>of() : e.ways();
            boolean goal = e.goal() != null && !e.goal().isBlank();
            String best = goal ? e.goal() : ways.isEmpty() || ways.get(0) == null ? "" : ways.get(0).text();
            if (best != null && !best.isBlank() && wayFilter == null) y = box(g, f, "Проще всего", best, x, y, w) + 8;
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
        for (int i = 0; i < list.size(); i++) {
            var it = list.get(i);
            int x = x0 + (i % COLS) * GRID;
            int ty = y + (i / COLS) * GRID;
            if (ty + GRID < top || ty > bottom) continue;
            boolean hover = my >= top && my < bottom && NightAfterPages.over(mx, my, x, ty, GRID - 1, GRID - 1);
            NightKit.tile(g, x, ty, GRID - 1, GRID - 1, sel != null && it.key().equals(sel.key()), hover, false);
            if (it.closed()) g.fill(x + 2, ty + 2, x + GRID - 3, ty + GRID - 3, 0x334ADE80);
            if (!it.hidden()) NightAfterPages.item(g, it.stack(), x + 4, ty + 4, 15);
            else g.text(host.font(), "?", x + 9, ty + 8, NightShell.MUTED, false);
            if (it.entry() == null) NightKit.dim(g, x + 2, ty + 2, GRID - 5, GRID - 5);
            if (hover) host.tooltip(it.name());
            final String key = it.key();
            int hy = Math.max(ty, top), hh = Math.min(ty + GRID - 1, bottom) - hy;
            if (hh > 0) hits.add(x, hy, GRID - 1, hh, () -> {
                selectedKey = key;
                content.offset = 0;
                wayFilter = null;
            });
        }
        return y + ((list.size() + COLS - 1) / COLS) * GRID;
    }

    // ---- input ----

    @Override
    public boolean click(NightSections.Host host, double mx, double my, int button) {
        return button == 0 && hits.click(mx, my);
    }

    @Override
    public boolean scroll(NightSections.Host host, double mx, double my, double amount) {
        if (my < NightKit.BODY_Y) return false;
        int view = NightKit.BOTTOM - NightKit.BODY_Y - 4;
        if (mx >= NightKit.SPLIT) return grid.wheel(amount, GRID, gridH, view);
        return content.wheel(amount, 20, contentH, view);
    }

    @Override
    public boolean key(NightSections.Host host, KeyEvent e) {
        if (e.key() == InputConstants.KEY_BACKSPACE && !query.isEmpty()) {
            query = query.substring(0, query.length() - 1);
            grid.offset = 0;
            return true;
        }
        return false;
    }

    @Override
    public boolean chars(NightSections.Host host, CharacterEvent e) {
        int cp = e.codepoint();
        if (!Character.isLetter(cp) && cp != ' ') return false;
        if (query.length() >= 24 || (cp == ' ' && query.isEmpty())) return true;
        query += new String(Character.toChars(cp));
        grid.offset = 0;
        return true;
    }
}
