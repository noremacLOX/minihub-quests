package dev.minihub.questshud;

import com.mojang.blaze3d.platform.InputConstants;
import dev.minihub.questwire.ItogiData;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/** Хроника (prototype V.feed after the match): every event of the match by time with filters; a row opens the map there. */
final class NightChroniclePage implements NightSections.Page {
    private static final String[] FILTERS = {"Все", "Клетки", "Покупки", "Задания", "Смерти"};
    private static final String[] CATS = {"", "cell", "shop", "quest", "death"};
    private static final int CHIP_Y = 84, TOP = 102, ROW = 14;

    private record Row(int t, String cat, String kind, UUID actor, int color, String name, String body, int coins) {}

    private final NightKit.Hits hits = new NightKit.Hits();
    private final NightKit.Scroll scroll = new NightKit.Scroll();
    private ItogiData.Match cached;
    private List<Row> rows = List.of();
    private List<Row> shown = List.of();
    private int filter = 0;
    private Row selected;
    private int cellCount, shopCount;

    @Override public String title() { return "Хроника"; }
    @Override public String icon() { return "race"; }
    @Override public boolean available(NightSections.Host host) { return NightAfterPages.matchAvailable(host); }
    @Override public String hint(NightSections.Host host) { return "Весь матч по минутам · клик по строке, подробности справа"; }

    @Override
    public void reset(NightSections.Host host) {
        scroll.offset = 0;
        cached = null;
    }

    private static String cat(String kind) {
        return switch (kind) {
            case "CELL" -> "cell";
            case "DEATH" -> "death";
            case "SABOTAGE", "SCAN" -> "shop";
            case "QUEST" -> "quest";
            default -> "other";
        };
    }

    /** Events plus the cell captures and purchases that have no event of their own (older archives), like ChroniclePanel. */
    private void build(ItogiData.Match m) {
        cached = m;
        selected = null;
        var out = new ArrayList<Row>();
        var cellEvents = new ArrayList<Row>();
        var shopEvents = new ArrayList<Row>();
        if (m.events() != null) for (var e : m.events()) {
            if (e == null) continue;
            String kind = e.kind() == null ? "" : e.kind();
            var who = NominationsCore.who(m, e.actor(), false);
            String body = e.text() == null ? "" : e.text();
            if (body.isEmpty()) {
                body = switch (kind) {
                    case "CELL" -> "закрыл «" + NightAfterPages.cellName(e.item()) + "»";
                    case "DEATH" -> "погиб";
                    case "SABOTAGE" -> "купил пакость";
                    case "SCAN" -> "купил разведку";
                    case "QUEST" -> "выполнил задание";
                    default -> kind.toLowerCase(java.util.Locale.ROOT);
                };
            }
            String name = "-".equals(who.name()) ? "" : who.name();
            if (!name.isEmpty() && body.startsWith(name)) body = body.substring(name.length()).stripLeading();
            // the server writes "<name> взял клетку" with the cell only in item(): name it in the row
            if ("CELL".equals(kind) && e.item() != null && !e.item().isEmpty()) {
                String cell = NightAfterPages.cellName(e.item());
                if (!cell.isEmpty() && !body.contains(cell)) body = body + " «" + cell + "»";
            }
            var row = new Row(e.t(), cat(kind), kind, e.actor(), who.color(), name, body, e.coins());
            out.add(row);
            if ("cell".equals(row.cat())) cellEvents.add(row);
            if ("shop".equals(row.cat())) shopEvents.add(row);
        }
        var cellItems = new ArrayList<String>();
        if (m.events() != null) for (var e : m.events()) if (e != null && "CELL".equals(e.kind())) cellItems.add(e.item() == null ? "" : e.item());
        if (m.cells() != null) for (var c : m.cells()) {
            if (c == null || c.t() < 0) continue;
            boolean dup = false;
            for (int i = 0; i < cellEvents.size() && i < cellItems.size(); i++) {
                if (cellItems.get(i).equals(c.item()) && Math.abs(cellEvents.get(i).t() - c.t()) <= 2) { dup = true; break; }
            }
            if (dup) continue;
            var who = NominationsCore.who(m, c.firstPlayer(), false);
            out.add(new Row(c.t(), "cell", "CELL", c.firstPlayer(), who.color(), "-".equals(who.name()) ? "" : who.name(),
                "закрыл «" + NightAfterPages.cellName(c.item()) + "»", 0));
        }
        if (m.coinLog() != null) for (var gain : m.coinLog()) {
            if (gain == null || gain.amount() >= 0) continue;
            boolean dup = false;
            for (var s : shopEvents) if (Math.abs(s.t() - gain.t()) <= 2 && Objects.equals(s.actor(), gain.player())) { dup = true; break; }
            if (dup) continue;
            var who = NominationsCore.who(m, gain.player(), false);
            String label = gain.label() == null || gain.label().isEmpty() ? "покупка" : gain.label();
            out.add(new Row(gain.t(), "shop", "SHOP", gain.player(), who.color(), "-".equals(who.name()) ? "" : who.name(),
                "купил «" + label + "» за " + (-gain.amount()), -gain.amount()));
        }
        out.sort(Comparator.comparingInt(Row::t));
        rows = List.copyOf(out);
        cellCount = 0;
        shopCount = 0;
        for (var r : rows) {
            if ("cell".equals(r.cat())) cellCount++;
            if ("shop".equals(r.cat())) shopCount++;
        }
        applyFilter();
    }

    private void applyFilter() {
        var list = new ArrayList<Row>();
        for (var r : rows) if (filter == 0 || r.cat().equals(CATS[filter])) list.add(r);
        shown = List.copyOf(list);
        if (selected != null && !shown.contains(selected)) selected = null;
        if (selected == null && !shown.isEmpty()) selected = shown.get(0);
    }

    @Override
    public void extract(GuiGraphicsExtractor g, NightSections.Host host, int mx, int my, float tick) {
        hits.clear();
        Font f = host.font();
        var view = host.view();
        var m = view == null ? null : view.match();
        if (m == null) {
            NightAfterPages.drawLoading(g, f, view);
            return;
        }
        if (m != cached) build(m);
        NightKit.strip(g, f, List.of(new NightKit.Kpi("Событий", String.valueOf(rows.size()), 0),
            new NightKit.Kpi("Клеток закрыто", String.valueOf(cellCount), 0),
            new NightKit.Kpi("Покупок", String.valueOf(shopCount), 0)));
        NightKit.split(g);
        int cx = NightKit.CX;
        for (int i = 0; i < FILTERS.length; i++) {
            int w = NightKit.chipWidth(f, FILTERS[i]);
            boolean hover = NightAfterPages.over(mx, my, cx, CHIP_Y, w, 13);
            NightKit.chip(g, f, cx, CHIP_Y, FILTERS[i], i == filter, hover);
            final int index = i;
            hits.add(cx, CHIP_Y, w, 13, () -> {
                filter = index;
                scroll.offset = 0;
                applyFilter();
            });
            cx += w + 4;
        }
        int bottom = NightKit.BOTTOM - 2;
        int content = shown.size() * ROW;
        scroll.clamp(content, bottom - TOP);
        if (shown.isEmpty()) {
            NightKit.empty(g, f, rows.isEmpty() ? "В этом матче не записано событий" : "Таких событий в матче не было",
                NightKit.CX, TOP, NightKit.CR - NightKit.CX, 60);
        }
        int x0 = NightKit.CX - 4, w0 = NightKit.CR - NightKit.CX + 4;
        g.enableScissor(x0, TOP, x0 + w0, bottom);
        int timeW = f.width("00:00");
        for (int i = 0; i < shown.size(); i++) {
            var r = shown.get(i);
            int y = TOP + i * ROW - scroll.offset;
            if (y + ROW < TOP || y > bottom) continue;
            boolean hover = my >= TOP && my < bottom && NightAfterPages.over(mx, my, x0, y, w0, ROW - 1);
            NightKit.row(g, x0, y, w0, ROW - 1, r == selected, hover);
            int ty = y + 3;
            g.text(f, NightKit.clock(r.t()), NightKit.CX, ty, NightKit.DIM, false);
            int x = NightKit.CX + timeW + 6;
            if (r.actor() != null) {
                NightAfterPages.head(g, host, r.actor(), x, y + 3, 8);
                x += 12;
            }
            if (!r.name().isEmpty()) {
                String name = NightKit.fit(f, r.name(), 80);
                NightAfterPages.bold(g, f, name, x, ty, NightAfterPages.opaque(r.color()));
                x += f.width(net.minecraft.network.chat.Component.literal(name).withStyle(net.minecraft.ChatFormatting.BOLD)) + 5;
            }
            int room = NightKit.CR - 2 - x;
            String body = NightKit.fit(f, r.body(), room);
            g.text(f, body, x, ty, NightShell.MUTED, false);
            if (hover && !body.equals(r.body())) host.tooltip((r.name().isEmpty() ? "" : r.name() + " ") + r.body());
            final Row row = r;
            hits.add(x0, Math.max(y, TOP), w0, Math.min(y + ROW, bottom) - Math.max(y, TOP), () -> selected = row);
        }
        g.disableScissor();
        NightAfterPages.scrollBar(g, NightKit.CR + 2, TOP, bottom - TOP, content, bottom - TOP, scroll.offset);
        drawDetail(g, host, f, mx, my);
    }

    private void drawDetail(GuiGraphicsExtractor g, NightSections.Host host, Font f, int mx, int my) {
        int x = NightKit.DX, w = NightKit.DR - NightKit.DX;
        int y = NightKit.BODY_Y + 8;
        if (selected == null) {
            NightKit.title(g, f, "Хроника матча", x, y, w, NightShell.INK);
            NightKit.wrap(g, f, "Весь матч по минутам: кто что закрыл, купил и выполнил.", x, y + 14, w, NightShell.MUTED, 5);
            return;
        }
        var r = selected;
        NightKit.title(g, f, NightKit.clock(r.t()), x, y, w, NightShell.GOLD);
        y += 14;
        if (r.actor() != null) {
            NightAfterPages.head(g, host, r.actor(), x + 1, y + 1, 16);
            NightKit.title(g, f, r.name().isEmpty() ? "?" : r.name(), x + 24, y + 5, w - 24, NightAfterPages.opaque(r.color()));
            y += 24;
        } else if (!r.name().isEmpty()) {
            NightKit.title(g, f, r.name(), x, y, w, NightAfterPages.opaque(r.color()));
            y += 14;
        }
        y = NightKit.wrap(g, f, r.body(), x, y, w, NightShell.INK, 6) + 4;
        if (r.coins() > 0) {
            String coins = ("QUEST".equals(r.kind()) ? "Награда: " : "Цена: ") + r.coins() + " " + NominationsCore.plural(r.coins(), "монета", "монеты", "монет");
            y = NightKit.wrap(g, f, coins, x, y, w, NightShell.GOLD, 2) + 4;
        }
        y += 4;
        var view = host.view();
        NightAfterPages.button(g, f, hits, x, y, w, 18, "Показать на карте", NightShell.Style.PRIMARY, view != null && host.legacy("map") != null, mx, my,
            () -> view.openMapAt(r.t()));
    }

    @Override
    public boolean click(NightSections.Host host, double mx, double my, int button) {
        return button == InputConstants.MOUSE_BUTTON_LEFT && hits.click(mx, my);
    }

    @Override
    public boolean scroll(NightSections.Host host, double mx, double my, double amount) {
        if (mx >= NightKit.SPLIT || my < TOP) return false;
        return scroll.wheel(amount, ROW * 3, shown.size() * ROW, NightKit.BOTTOM - 2 - TOP);
    }

    @Override
    public boolean key(NightSections.Host host, net.minecraft.client.input.KeyEvent e) {
        if (shown.isEmpty() || (e.key() != InputConstants.KEY_UP && e.key() != InputConstants.KEY_DOWN)) return false;
        int at = Math.max(0, shown.indexOf(selected));
        at = Math.clamp(at + (e.key() == InputConstants.KEY_UP ? -1 : 1), 0, shown.size() - 1);
        selected = shown.get(at);
        int y = at * ROW, view = NightKit.BOTTOM - 2 - TOP;
        if (y < scroll.offset) scroll.offset = y;
        else if (y + ROW > scroll.offset + view) scroll.offset = y + ROW - view;
        return true;
    }
}
