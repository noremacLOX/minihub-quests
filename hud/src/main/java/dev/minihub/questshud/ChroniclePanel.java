package dev.minihub.questshud;

import com.mojang.blaze3d.platform.InputConstants;
import dev.minihub.questwire.ItogiData;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/** Хроника: every event, cell capture and purchase of the match by time; click a row to open the map at that moment. */
public final class ChroniclePanel implements ItogiPanel {
    private static final String[] FILTERS = {"Все", "Клетки", "Смерти", "Магазин"};
    private static final String[] CATS = {"", "cell", "death", "shop"};
    private static final int ROW = 13, SCROLLBAR = 8;

    private record Row(int t, String cat, int color, String name, String body) {}

    private ItogiData.Match cached;
    private List<Row> rows = List.of();
    private int filter, scroll, content, viewH;
    private int listX, listY, listW, listH;
    private final List<int[]> chipHits = new ArrayList<>(); // x, y, w, h, index
    private boolean dragBar;

    @Override public String icon() { return "feed"; }
    @Override public String title() { return "Хроника"; }
    @Override public void reset(ItogiView view) { scroll = 0; filter = 0; cached = null; dragBar = false; }

    private static String cat(String kind) {
        return switch (kind) {
            case "CELL" -> "cell";
            case "DEATH" -> "death";
            case "SABOTAGE", "SCAN" -> "shop";
            default -> "other";
        };
    }

    private List<Row> build(NominationCanvas c, ItogiData.Match m) {
        var out = new ArrayList<Row>();
        var cellKeys = new ArrayList<int[]>();
        var cellItems = new ArrayList<String>();
        var shopTimes = new ArrayList<Object[]>();
        for (var e : m.events()) {
            var who = NominationsCore.who(m, e.actor(), false);
            String body = e.text() == null ? "" : e.text();
            String kind = e.kind() == null ? "" : e.kind();
            if (body.isEmpty()) {
                body = switch (kind) {
                    case "CELL" -> "закрыл «" + c.itemName(e.item() == null ? "" : e.item()) + "»";
                    case "DEATH" -> "погиб";
                    case "SABOTAGE" -> "купил диверсию";
                    case "SCAN" -> "купил скан";
                    case "QUEST" -> "выполнил квест";
                    default -> kind.toLowerCase(java.util.Locale.ROOT);
                };
            }
            // event text usually begins with the actor's name: draw that part in the player's colour
            String name = who.name();
            if (!"-".equals(name) && body.startsWith(name)) body = body.substring(name.length()).stripLeading();
            else if ("-".equals(name)) name = "";
            out.add(new Row(e.t(), cat(kind), who.color(), name, body));
            if ("CELL".equals(kind)) { cellKeys.add(new int[]{e.t()}); cellItems.add(e.item() == null ? "" : e.item()); }
            if ("SABOTAGE".equals(kind) || "SCAN".equals(kind)) shopTimes.add(new Object[]{e.t(), e.actor()});
        }
        if (m.cells() != null) {
            for (var cell : m.cells()) {
                if (cell.t() < 0) continue;
                boolean dup = false;
                for (int i = 0; i < cellKeys.size(); i++) {
                    if (cellItems.get(i).equals(cell.item()) && Math.abs(cellKeys.get(i)[0] - cell.t()) <= 2) { dup = true; break; }
                }
                if (dup) continue;
                var who = NominationsCore.who(m, cell.firstPlayer(), false);
                out.add(new Row(cell.t(), "cell", who.color(), "-".equals(who.name()) ? "" : who.name(),
                    "закрыл «" + c.itemName(cell.item()) + "»"));
            }
        }
        if (m.coinLog() != null) {
            for (var g : m.coinLog()) {
                if (g.amount() >= 0) continue;
                boolean dup = false;
                for (var s : shopTimes) {
                    if (Math.abs((int) s[0] - g.t()) <= 2 && java.util.Objects.equals(s[1], g.player())) { dup = true; break; }
                }
                if (dup) continue;
                var who = NominationsCore.who(m, g.player(), false);
                String label = g.label() == null || g.label().isEmpty() ? "покупка" : g.label();
                out.add(new Row(g.t(), "shop", who.color(), "-".equals(who.name()) ? "" : who.name(),
                    "купил «" + label + "» за " + (-g.amount())));
            }
        }
        out.sort(Comparator.comparingInt(Row::t));
        return out;
    }

    @Override
    public void extract(GuiGraphicsExtractor g, ItogiView view, int x, int y, int w, int h, int mx, int my, float tick) {
        var c = new NominationMcCanvas(g, view);
        var m = view.match();
        if (m == null) { c.text("Загрузка…", x + 10, y + 10, c.muted()); return; }
        if (m != cached) { cached = m; rows = build(c, m); scroll = 0; }
        int pad = 8;
        // chips
        chipHits.clear();
        int cx = x + pad, cy = y + pad;
        for (int i = 0; i < FILTERS.length; i++) {
            int cw = c.width(FILTERS[i]) + 14;
            view.button(g, cx, cy, cw, 14, FILTERS[i], i == filter, mx, my);
            chipHits.add(new int[]{cx, cy, cw, 14, i});
            cx += cw + 4;
        }
        String hint = "Клик по строке · перемотать карту к этому моменту";
        c.text(hint, x + w - pad - c.width(hint), cy + 3, c.muted());

        listX = x + pad; listY = cy + 14 + 6; listW = w - pad * 2; listH = y + h - pad - listY;
        c.frame(listX, listY, listW, listH, c.paper(), c.line());
        var shown = new ArrayList<Row>();
        for (var r : rows) if (filter == 0 || r.cat().equals(CATS[filter])) shown.add(r);
        viewH = listH - 4;
        content = shown.size() * ROW;
        scroll = Math.clamp(scroll, 0, Math.max(0, content - viewH));
        if (shown.isEmpty()) c.text("Пока тихо", listX + 6, listY + 6, c.muted());
        c.clip(listX + 1, listY + 2, listX + listW - 1, listY + listH - 2);
        int textRoom = listW - 12 - (content > viewH ? SCROLLBAR : 0);
        int first = scroll / ROW;
        for (int i = first; i < shown.size(); i++) {
            int ry = listY + 2 + i * ROW - scroll;
            if (ry > listY + listH) break;
            var r = shown.get(i);
            boolean over = mx >= listX && mx < listX + listW - SCROLLBAR && my >= Math.max(ry, listY + 2) && my < Math.min(ry + ROW, listY + listH - 2);
            if (over) c.fill(listX + 1, ry, listX + listW - 1, ry + ROW, c.card());
            String clock = NominationsCore.clock(r.t());
            int tx = listX + 6;
            c.text(clock, tx, ry + 3, c.muted());
            int bx = tx + c.width("00:00") + 6;
            c.fill(bx, ry + 3, bx + 7, ry + 10, (r.color() | 0xFF000000));
            int px = bx + 11;
            int room = listX + 6 + textRoom - px;
            String full = (r.name().isEmpty() ? "" : r.name() + " ") + r.body();
            if (c.width(full) <= room) {
                if (!r.name().isEmpty()) {
                    c.text(r.name(), px, ry + 3, r.color() | 0xFF000000);
                    c.text(r.body(), px + c.width(r.name() + " "), ry + 3, c.ink());
                } else c.text(r.body(), px, ry + 3, c.ink());
            } else {
                c.text(c.fit(full, room), px, ry + 3, c.ink());
                if (over) view.tooltip(full);
            }
            c.fill(listX + 4, ry + ROW - 1, listX + listW - 4, ry + ROW, c.line() & 0x80FFFFFF);
        }
        c.unclip();
        if (content > viewH) {
            int th = Math.max(12, viewH * viewH / content);
            int ty = listY + 2 + (viewH - th) * scroll / Math.max(1, content - viewH);
            c.fill(listX + listW - SCROLLBAR + 2, listY + 2, listX + listW - 3, listY + listH - 2, c.line() & 0x60FFFFFF);
            c.fill(listX + listW - SCROLLBAR + 2, ty, listX + listW - 3, ty + th, c.muted());
        }
        shownCache = shown;
    }

    private List<Row> shownCache = List.of();

    private void dragTo(double my) {
        int track = Math.max(1, viewH - Math.max(12, viewH * viewH / Math.max(1, content)));
        double frac = (my - listY - 2 - Math.max(12, viewH * viewH / Math.max(1, content)) / 2.0) / track;
        scroll = (int) Math.clamp(Math.round(frac * (content - viewH)), 0, Math.max(0, content - viewH));
    }

    @Override
    public boolean click(ItogiView view, double mx, double my, int button) {
        if (button != InputConstants.MOUSE_BUTTON_LEFT) return false;
        for (var chip : chipHits) {
            if (mx >= chip[0] && my >= chip[1] && mx < chip[0] + chip[2] && my < chip[1] + chip[3]) {
                filter = chip[4];
                scroll = 0;
                return true;
            }
        }
        if (mx < listX || mx >= listX + listW || my < listY + 2 || my >= listY + listH - 2) return false;
        if (content > viewH && mx >= listX + listW - SCROLLBAR) { dragBar = true; dragTo(my); return true; }
        int index = (int) ((my - listY - 2 + scroll) / ROW);
        if (index < 0 || index >= shownCache.size()) return false;
        view.openMapAt(shownCache.get(index).t());
        return true;
    }

    @Override
    public boolean drag(ItogiView view, double mx, double my, double dx, double dy) {
        if (!dragBar) return false;
        dragTo(my);
        return true;
    }

    @Override
    public boolean release(ItogiView view, double mx, double my) {
        boolean was = dragBar;
        dragBar = false;
        return was;
    }

    @Override
    public boolean scroll(ItogiView view, double mx, double my, double amount) {
        if (content <= viewH) return false;
        scroll = Math.clamp(scroll - (int) Math.signum(amount) * ROW * 3, 0, content - viewH);
        return true;
    }
}
