package dev.minihub.questshud;

import com.mojang.blaze3d.platform.InputConstants;
import dev.minihub.questwire.CatalogDisplay;
import dev.minihub.questwire.JournalAction;
import dev.minihub.questwire.JournalState;
import dev.minihub.questwire.ShopSection;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.KeyEvent;

/**
 * "Магазин" (prototype V.shop) inside the journal: the offer categories (sub-sections in the drilled rail, else chips in
 * the strip), offer tiles in three columns and the selected offer with price, target choice and the buy / equip button.
 * Buying rules are the journal's (canAct / act).
 */
final class NightShopPage implements NightSections.Page {
    private static final int TOP = 84, TW = 108, TH = 36, ROW = 42;
    private static final int[] COL_X = {9, 123, 237};
    private static final int TROW = 14;
    private static final String NOTE = "Монеты дают за клетки и задания";

    private final NightKit.Hits hits = new NightKit.Hits();
    private final NightKit.Scroll scroll = new NightKit.Scroll();
    private final NightKit.Scroll targetScroll = new NightKit.Scroll();
    private String section;
    private String offer;
    private String target;
    private boolean confirming;
    private long confirmAt;
    private int targetTop, targetRows, targetCount;
    /** Top of the offer grid: TOP under the chip strip, higher while the rail lists the categories. */
    private int listTop = TOP;

    @Override public String title() { return "Магазин"; }
    @Override public String icon() { return BingoTabs.ICON_SHOP; }

    @Override public boolean available(NightSections.Host host) { return host.journal() != null; }

    @Override
    public void reset(NightSections.Host host) {
        section = null;
        offer = null;
        target = null;
        confirming = false;
        confirmAt = 0;
        scroll.offset = 0;
        targetScroll.offset = 0;
    }

    @Override public String hint(NightSections.Host host) { return "Стрелки: товар · Enter: купить"; }

    // ---- sub-sections: the offer categories in catalog order ----

    @Override
    public List<NightSections.Sub> subs(NightSections.Host host) {
        var journal = host.journal();
        var offers = journal == null ? null : journal.offers();
        if (offers == null) return List.of();
        var tabs = tabs(journal.catalog(), offers);
        if (tabs.size() < 2) return List.of();
        var out = new ArrayList<NightSections.Sub>(tabs.size());
        for (var t : tabs) {
            String title = t.title() == null || t.title().isEmpty() ? t.id() : t.title();
            out.add(new NightSections.Sub(t.id(), tabIcon(t.id()), title));
        }
        return out;
    }

    @Override public String sub(NightSections.Host host) { return section; }

    @Override
    public void openSub(NightSections.Host host, String id) {
        var journal = host.journal();
        if (id == null || journal == null) return;
        openSection(journal.catalog(), journal, id);
    }

    private static String tabIcon(String id) {
        return switch (id) {
            case "EFFECTS" -> "effects";
            case "SCAN" -> "search";
            case "CHAOS" -> "chaos";
            case "HELP" -> "teams";
            default -> BingoTabs.ICON_SHOP;
        };
    }

    // ---- data ----

    private record Tab(String id, String title) {}

    /** Display data of an offer; the same fallback as JournalScreen.offerDisplay for servers without the catalog payload. */
    static CatalogDisplay.OfferView display(CatalogDisplay catalog, JournalState.Offer item) {
        var display = catalog == null ? null : catalog.offers().get(item.id());
        if (display != null) return display;
        boolean scan = item.section() == ShopSection.SCAN;
        return new CatalogDisplay.OfferView(item.section().name(), item.section().title, "", scan || "teammate".equals(item.id()),
            scan ? "Выбери цель поиска" : "Выбери тиммейта",
            scan ? "В этом измерении нет доступных целей" : "Нет тиммейтов в игре",
            item.section() == ShopSection.CHAOS || "reroll".equals(item.id()));
    }

    private static List<Tab> tabs(CatalogDisplay catalog, List<JournalState.Offer> offers) {
        List<Tab> out = new ArrayList<>();
        for (var o : offers) {
            var d = display(catalog, o);
            var tab = new Tab(d.section(), d.sectionTitle());
            if (!out.contains(tab)) out.add(tab);
        }
        return out;
    }

    private static List<JournalState.Offer> inTab(CatalogDisplay catalog, List<JournalState.Offer> offers, String tab) {
        List<JournalState.Offer> out = new ArrayList<>();
        for (var o : offers) if (display(catalog, o).section().equals(tab)) out.add(o);
        return out;
    }

    /** Resolves the current section and offer (kept by id across snapshot updates); returns the offers of the section. */
    private List<JournalState.Offer> resolve(CatalogDisplay catalog, List<JournalState.Offer> offers) {
        var tabs = tabs(catalog, offers);
        if (tabs.isEmpty()) { section = null; select(null); return List.of(); }
        if (offer != null && section == null) {
            for (var o : offers) if (o.id().equals(offer)) section = display(catalog, o).section();
        }
        boolean known = false;
        for (var t : tabs) if (t.id().equals(section)) known = true;
        if (!known) { section = tabs.get(0).id(); scroll.offset = 0; }
        var list = inTab(catalog, offers, section);
        boolean has = false;
        for (var o : list) if (o.id().equals(offer)) has = true;
        if (!has) select(list.isEmpty() ? null : list.get(0).id());
        return list;
    }

    private void openSection(CatalogDisplay catalog, NightSections.JournalHost journal, String id) {
        if (id.equals(section) || journal.offers() == null) return;
        section = id;
        scroll.offset = 0;
        var in = inTab(catalog, journal.offers(), id);
        select(in.isEmpty() ? null : in.get(0).id());
    }

    private void select(String id) {
        if (Objects.equals(offer, id)) return;
        offer = id;
        target = null;
        confirming = false;
        confirmAt = 0;
        targetScroll.offset = 0;
    }

    private static List<JournalState.Target> targets(JournalState data, String offerId) {
        List<JournalState.Target> out = new ArrayList<>();
        for (var t : data.targets()) if (t.offer().equals(offerId)) out.add(t);
        return out;
    }

    private boolean canAct(JournalState data, CatalogDisplay catalog, JournalState.Offer item) {
        if (!item.blocked().isEmpty()) return false;
        if (!item.owned() && data.coins() < item.price()) return false;
        if (!display(catalog, item).target()) return true;
        for (var t : targets(data, item.id())) if (t.id().equals(target)) return true;
        return false;
    }

    private void act(NightSections.JournalHost journal) {
        var data = journal.data();
        if (data == null || offer == null) return;
        JournalState.Offer item = null;
        for (var o : journal.offers()) if (o.id().equals(offer)) item = o;
        if (item == null || !canAct(data, journal.catalog(), item)) return;
        if (display(journal.catalog(), item).confirm() && !confirming) {
            confirming = true;
            confirmAt = System.nanoTime();
            return;
        }
        // a double click (or Enter twice) must not confirm in the same breath
        if (confirming && System.nanoTime() - confirmAt < 300_000_000L) return;
        JournalAction.Kind kind = item.active() ? JournalAction.Kind.UNEQUIP
            : item.owned() ? JournalAction.Kind.EQUIP : JournalAction.Kind.BUY;
        journal.send(kind, item.id(), target == null ? "" : target);
        confirming = false;
    }

    // ---- drawing ----

    @Override
    public void extract(GuiGraphicsExtractor g, NightSections.Host host, int mx, int my, float tick) {
        hits.clear();
        var font = host.font();
        var journal = host.journal();
        JournalState data = journal == null ? null : journal.data();
        if (data == null) {
            NightKit.stripLine(g);
            NightKit.empty(g, font, "Магазин загружается…", 0, NightKit.BODY_Y, 566, NightKit.BOTTOM - NightKit.BODY_Y);
            return;
        }
        var catalog = journal.catalog();
        var offers = journal.offers() == null ? List.<JournalState.Offer>of() : journal.offers();
        var list = resolve(catalog, offers);
        var tabs = tabs(catalog, offers);
        // the rail lists the categories: no chip strip, the grid and the detail start under the top bar
        boolean drilled = tabs.size() >= 2 && host.drilled();
        listTop = drilled ? NightKit.LIFT_Y + 7 : TOP;
        if (drilled) {
            NightKit.split(g, NightKit.LIFT_Y);
            coins(g, font, data);
        } else {
            NightKit.stripLine(g);
            chips(g, font, catalog, journal, tabs, mx, my);
            NightKit.split(g);
        }
        if (list.isEmpty()) {
            NightKit.empty(g, font, "Сейчас в магазине ничего нет", NightKit.CX, NightKit.BODY_Y, NightKit.CR - NightKit.CX, NightKit.BOTTOM - NightKit.BODY_Y);
            return;
        }
        int top = listTop;
        int rows = (list.size() + 2) / 3;
        int content = rows * ROW - (ROW - TH);
        int view = NightKit.BOTTOM - top;
        scroll.clamp(content, view);
        JournalState.Offer sel = null;
        g.enableScissor(0, top - 3, NightKit.SPLIT, NightKit.BOTTOM);
        for (int i = 0; i < list.size(); i++) {
            var o = list.get(i);
            if (o.id().equals(offer)) sel = o;
            int x = COL_X[i % 3];
            int y = top + (i / 3) * ROW - scroll.offset;
            if (y + TH <= top - 3 || y >= NightKit.BOTTOM) continue;
            boolean over = my >= top && my < NightKit.BOTTOM && NightMatchPages.inside(mx, my, x, y, TW, TH);
            tile(g, host, font, data, catalog, o, x, y, o.id().equals(offer), over);
            String id = o.id();
            hits.add(x, Math.max(y, top), TW, Math.min(y + TH, NightKit.BOTTOM) - Math.max(y, top), () -> select(id));
        }
        g.disableScissor();
        NightMatchPages.scrollbar(g, NightKit.CR + 4, top, NightKit.BOTTOM, scroll.offset, content);
        if (sel != null) detail(g, host, font, journal, data, catalog, sel, mx, my, drilled ? -17 : 0);
    }

    /** Drilled rail: the coin balance and the note at the top of the detail column, where the strip was. */
    private static void coins(GuiGraphicsExtractor g, Font font, JournalState data) {
        int x = NightKit.DX, w = NightKit.DR - NightKit.DX;
        JournalScreen.coin(g, x, NightKit.LIFT_Y + 6);
        var value = NightMatchPages.bold(NominationsCore.group(data.coins()));
        g.text(font, value, x + 12, NightKit.LIFT_Y + 7, NightShell.GOLD, false);
        int vx = x + 12 + font.width(value) + 4;
        NightKit.cut(g, font, NominationsCore.plural(data.coins(), "монета", "монеты", "монет"), vx, NightKit.LIFT_Y + 7, x + w - vx, NightShell.MUTED);
        NightKit.small(g, font, NOTE, x, NightKit.LIFT_Y + 19, w, NightShell.MUTED);
    }

    /** Not drilled: the category chips in the strip (one "…" chip when they do not fit) and the note at its right. */
    private void chips(GuiGraphicsExtractor g, Font font, CatalogDisplay catalog, NightSections.JournalHost journal, List<Tab> tabs,
            int mx, int my) {
        int cx = NightKit.CX;
        int moreW = NightKit.chipWidth(font, "…");
        for (int i = 0; i < tabs.size(); i++) {
            var t = tabs.get(i);
            String title = NightKit.fit(font, t.title(), 90);
            int w = NightKit.chipWidth(font, title);
            boolean last = i == tabs.size() - 1;
            if (cx + w + (last ? 0 : 5 + moreW) > NightKit.DR) {
                // no room for the rest: one "…" chip steps to the next section (gold while a hidden one is open)
                boolean hiddenOn = false;
                int current = 0;
                for (int j = 0; j < tabs.size(); j++) {
                    if (tabs.get(j).id().equals(section)) current = j;
                    if (j >= i && tabs.get(j).id().equals(section)) hiddenOn = true;
                }
                String nextId = tabs.get((current + 1) % tabs.size()).id();
                boolean over = NightMatchPages.inside(mx, my, cx, 49, moreW, 13);
                NightKit.chip(g, font, cx, 49, "…", hiddenOn, over);
                hits.add(cx, 49, moreW, 13, () -> openSection(catalog, journal, nextId));
                cx += moreW + 5;
                break;
            }
            boolean over = NightMatchPages.inside(mx, my, cx, 49, w, 13);
            NightKit.chip(g, font, cx, 49, title, t.id().equals(section), over);
            String id = t.id();
            hits.add(cx, 49, w, 13, () -> openSection(catalog, journal, id));
            cx += w + 5;
        }
        int noteW = Math.round(font.width(NOTE) * .8f);
        if (cx + 8 < NightKit.DR - noteW) NightMatchPages.scaled(g, font, NOTE, NightKit.DR - noteW, 52, .8f, NightShell.MUTED);
    }

    private static boolean locked(JournalState data, JournalState.Offer o) {
        return !o.blocked().isEmpty() || !o.owned() && o.price() > data.coins();
    }

    private static void art(GuiGraphicsExtractor g, NightSections.Host host, CatalogDisplay catalog, JournalState.Offer o,
            int x, int y, int size) {
        if (!NightMatchPages.packArt(g, host.minecraft(), display(catalog, o).texture(), x, y, size)) {
            JournalScreen.shopArt(g, o.id(), o.icon(), x, y, size);
        }
    }

    private static void tile(GuiGraphicsExtractor g, NightSections.Host host, Font font, JournalState data, CatalogDisplay catalog,
            JournalState.Offer o, int x, int y, boolean selected, boolean over) {
        NightKit.tile(g, x, y, TW, TH, selected, over, false);
        NightMatchPages.iconBox(g, x + 4, y + 4, 28);
        art(g, host, catalog, o, x + 6, y + 6, 24);
        int tx = x + 36, tw = TW - 40;
        var lines = NightKit.lines(font, o.title(), Math.round(tw / .8f));
        int shown = Math.min(2, lines.size());
        for (int i = 0; i < shown; i++) {
            String line = lines.get(i);
            if (i == 1 && lines.size() > 2) line = NightKit.fit(font, line + "…", Math.round(tw / .8f));
            NightMatchPages.scaled(g, font, line, tx, y + 5 + i * 8, .8f, NightShell.INK);
        }
        int py = y + TH - 12;
        if (o.active()) NightMatchPages.scaled(g, font, "надето", tx, py + 1, .8f, NightShell.MINT);
        else if (o.owned()) NightMatchPages.scaled(g, font, "куплено", tx, py + 1, .8f, NightShell.MINT);
        else {
            JournalScreen.coin(g, tx, py);
            NightMatchPages.scaled(g, font, String.valueOf(o.price()), tx + 11, py + 1, .8f, NightShell.GOLD);
        }
        if (locked(data, o)) NightKit.dim(g, x + 2, y + 2, TW - 4, TH - 4);
    }

    private void detail(GuiGraphicsExtractor g, NightSections.Host host, Font font, NightSections.JournalHost journal,
            JournalState data, CatalogDisplay catalog, JournalState.Offer o, int mx, int my, int dy) {
        int x = NightKit.DX, w = NightKit.DR - NightKit.DX;
        var display = display(catalog, o);
        boolean effects = o.section() == ShopSection.EFFECTS;
        var choices = display.target() ? targets(data, o.id()) : List.<JournalState.Target>of();
        if (target != null && choices.stream().noneMatch(t -> t.id().equals(target))) target = null;
        NightMatchPages.iconBox(g, x, 82 + dy, 28);
        art(g, host, catalog, o, x + 2, 84 + dy, 24);
        if (NightKit.lines(font, o.title(), w - 34).size() > 1) NightKit.wrap(g, font, o.title(), x + 34, 85 + dy, w - 34, NightShell.INK, 2);
        else NightKit.title(g, font, o.title(), x + 34, 92 + dy, w - 34, NightShell.INK);
        int y = NightKit.wrap(g, font, o.description(), x, 116 + dy, w, NightShell.MUTED, display.target() ? 3 : 8) + 6;
        if (o.active()) g.text(font, "Надето", x, y, NightShell.MINT, false);
        else if (o.owned()) g.text(font, "Уже куплено", x, y, NightShell.MINT, false);
        else {
            g.text(font, "Цена", x, y, NightShell.MUTED, false);
            int cx = x + font.width("Цена") + 4;
            JournalScreen.coin(g, cx, y - 1);
            cx += 12;
            String price = String.valueOf(o.price());
            g.text(font, NightMatchPages.bold(price), cx, y, NightShell.GOLD, false);
            cx += font.width(NightMatchPages.bold(price));
            int left = data.coins() - o.price();
            String rest = left >= 0 ? " · останется " + left : " · не хватает " + (-left);
            NightKit.cut(g, font, rest, cx, y, x + w - cx, left >= 0 ? NightShell.MUTED : NightShell.ROSE);
        }
        y += 12;
        if (!o.blocked().isEmpty()) y = NightKit.wrap(g, font, o.blocked(), x, y, w, NightShell.ROSE, 2) + 2;
        boolean extra = confirming || effects;
        int buttonsTop = extra ? 272 : 296;
        if (display.target()) {
            y += 2;
            NightKit.cut(g, font, display.targetPrompt(), x, y, w, NightShell.MUTED);
            y += 11;
            if (choices.isEmpty()) {
                NightKit.wrap(g, font, display.emptyTargets(), x, y, w, NightShell.INK, 2);
                targetRows = 0;
            } else {
                targetTop = y;
                targetRows = Math.max(1, Math.min(6, (buttonsTop - 4 - y) / TROW));
                targetCount = choices.size();
                targetScroll.clamp(choices.size() * TROW, targetRows * TROW);
                int bottom = y + targetRows * TROW;
                g.enableScissor(NightKit.SPLIT + 2, y, 566, bottom);
                for (int i = 0; i < choices.size(); i++) {
                    var c = choices.get(i);
                    int ry = y + i * TROW - targetScroll.offset;
                    if (ry + TROW <= y || ry >= bottom) continue;
                    boolean over = my >= y && my < bottom && NightMatchPages.inside(mx, my, x, ry, w, TROW - 1);
                    NightKit.row(g, x, ry, w, TROW - 1, c.id().equals(target), over);
                    NightKit.cut(g, font, c.title(), x + 5, ry + 3, w - 10, c.id().equals(target) ? NightShell.INK : NightShell.MUTED);
                    String id = c.id();
                    hits.add(x, Math.max(ry, y), w, Math.min(ry + TROW - 1, bottom) - Math.max(ry, y), () -> {
                        target = id;
                        confirming = false;
                    });
                }
                g.disableScissor();
                NightMatchPages.scrollbar(g, x + w + 3, y, bottom, targetScroll.offset, choices.size() * TROW);
            }
        } else targetRows = 0;
        // buttons
        boolean ok = canAct(data, catalog, o);
        String label = o.active() ? (confirming ? "Точно снять?" : "Снять") : o.owned() ? (confirming ? "Точно надеть?" : "Надеть")
            : !o.blocked().isEmpty() ? "Недоступно"
            : data.coins() < o.price() ? "Не хватает монет"
            : display.target() && target == null ? "Выбери цель"
            : confirming ? "Точно купить?" : "Купить за " + o.price();
        boolean over = NightMatchPages.inside(mx, my, x, 296, w, 20);
        NightShell.button(g, font, x, 296, w, 20, label, NightShell.Style.PRIMARY, ok, over && ok);
        if (over && ok) NightMatchPages.hand(g);
        hits.add(x, 296, w, 20, () -> act(journal));
        if (confirming) {
            boolean co = NightMatchPages.inside(mx, my, x, 272, w, 18);
            NightShell.button(g, font, x, 272, w, 18, "Отменить", NightShell.Style.PLAIN, true, co);
            if (co) NightMatchPages.hand(g);
            hits.add(x, 272, w, 18, () -> confirming = false);
        } else if (effects) {
            boolean custom = dev.minihub.questwire.EffectDef.customId(o.id());
            boolean canDraw = ClientPlayNetworking.canSend(dev.minihub.questwire.EffectWire.Submit.TYPE);
            int half = (w - 4) / 2;
            int dx = x;
            int dw = w;
            if (custom) {
                boolean trying = o.id().equals(EffectClient.tryOnId);
                long left = Math.max(0, (EffectClient.tryOnEnd - System.currentTimeMillis() + 999) / 1000);
                boolean canTry = ClientPlayNetworking.canSend(dev.minihub.questwire.EffectWire.TryOn.TYPE);
                boolean to = NightMatchPages.inside(mx, my, x, 272, half, 18);
                NightShell.button(g, font, x, 272, half, 18, trying ? "Примерка " + left + " с" : "Примерить", NightShell.Style.PLAIN, canTry, to && canTry);
                if (to && canTry) NightMatchPages.hand(g);
                String id = o.id();
                hits.add(x, 272, half, 18, () -> {
                    if (ClientPlayNetworking.canSend(dev.minihub.questwire.EffectWire.TryOn.TYPE)) {
                        ClientPlayNetworking.send(new dev.minihub.questwire.EffectWire.TryOn(id.equals(EffectClient.tryOnId) ? "" : id));
                    }
                });
                dx = x + half + 4;
                dw = w - half - 4;
            }
            boolean dov = NightMatchPages.inside(mx, my, dx, 272, dw, 18);
            NightShell.button(g, font, dx, 272, dw, 18, "Нарисовать", NightShell.Style.PLAIN, canDraw, dov && canDraw);
            if (dov && canDraw) NightMatchPages.hand(g);
            hits.add(dx, 272, dw, 18, () -> {
                if (!ClientPlayNetworking.canSend(dev.minihub.questwire.EffectWire.Submit.TYPE)) return;
                var mc = host.minecraft();
                if (mc != null) mc.gui.setScreen(new EffectEditorScreen(journal.screen(), EffectEditorScreen.Mode.PLAYER, null, null));
            });
        }
    }

    // ---- input ----

    @Override
    public boolean click(NightSections.Host host, double mx, double my, int button) {
        return button == InputConstants.MOUSE_BUTTON_LEFT && hits.click(mx, my);
    }

    @Override
    public boolean scroll(NightSections.Host host, double mx, double my, double amount) {
        var journal = host.journal();
        if (journal == null || journal.data() == null) return false;
        if (mx >= NightKit.SPLIT) {
            if (targetRows > 0 && my >= targetTop && my < targetTop + targetRows * TROW) {
                return targetScroll.wheel(amount, TROW, targetCount * TROW, targetRows * TROW);
            }
            return false;
        }
        if (journal.offers() == null) return false;
        var list = inTab(journal.catalog(), journal.offers(), section == null ? "" : section);
        int rows = (list.size() + 2) / 3;
        return scroll.wheel(amount, ROW, rows * ROW - (ROW - TH), NightKit.BOTTOM - listTop);
    }

    @Override
    public boolean key(NightSections.Host host, KeyEvent e) {
        var journal = host.journal();
        if (journal == null || journal.data() == null) return false;
        int key = e.key();
        if (key == InputConstants.KEY_RETURN || key == InputConstants.KEY_NUMPADENTER) {
            act(journal);
            return true;
        }
        int dir = switch (key) {
            case InputConstants.KEY_LEFT -> -1;
            case InputConstants.KEY_RIGHT -> 1;
            case InputConstants.KEY_UP -> -3;
            case InputConstants.KEY_DOWN -> 3;
            default -> 0;
        };
        if (dir == 0) return false;
        var offers = journal.offers();
        if (offers == null) return false;
        var list = resolve(journal.catalog(), offers);
        if (list.isEmpty()) return false;
        int index = 0;
        for (int i = 0; i < list.size(); i++) if (list.get(i).id().equals(offer)) index = i;
        index = Math.clamp(index + dir, 0, list.size() - 1);
        select(list.get(index).id());
        int y = (index / 3) * ROW;
        int view = NightKit.BOTTOM - listTop;
        if (y < scroll.offset) scroll.offset = y;
        else if (y + TH > scroll.offset + view) scroll.offset = y + TH - view;
        return true;
    }
}
