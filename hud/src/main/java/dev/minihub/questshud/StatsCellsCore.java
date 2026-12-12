package dev.minihub.questshud;

import dev.minihub.questwire.ItogiData;
import java.text.Collator;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Layout and state of the all-time Bingo cells tab (idea 18), written against {@link StatsCanvas}. */
final class StatsCellsCore {
    interface Host {
        ItogiData.CellStats cells();
        String error();
        /** Nick of the selected player (his own cells are shown unless "all players" is picked), null = no player. */
        default String playerName() { return null; }
        String itemName(String registryId);
        void tooltip(String text);
        int ink();
        int muted();
        int accent();
        int card();
        int line();
        int paper();
    }

    private enum Sort { APPEARED, COMPLETED, MISSED, NAME }

    private enum Filter { ALL, CLOSED, NEVER }

    private record Hit(int x, int y, int w, int h, Runnable run, String tip) {
        boolean has(double mx, double my) { return mx >= x && my >= y && mx < x + w && my < y + h; }
    }

    private static final int ROW = 30;
    private static final Collator RU = Collator.getInstance(Locale.forLanguageTag("ru"));

    private Sort sort = Sort.APPEARED;
    private Filter filter = Filter.ALL;
    private boolean showAll;
    private final StringBuilder query = new StringBuilder();
    private int scroll;
    private final List<Hit> hits = new ArrayList<>();
    private final Map<String, String> names = new HashMap<>();
    private int visibleRows = 1;

    void reset() { scroll = 0; query.setLength(0); showAll = false; filter = Filter.ALL; sort = Sort.APPEARED; }

    /** true when the panel should request everyone's summary instead of one player's cells. */
    boolean wantsAll() { return showAll; }

    boolean typed(int codePoint) {
        if (codePoint < 32 || codePoint == 127 || query.length() >= 24) return false;
        query.appendCodePoint(codePoint);
        scroll = 0;
        return true;
    }

    /** Backspace removes a letter, Esc clears the search; false if there is nothing to do. */
    boolean backspace() {
        if (query.isEmpty()) return false;
        query.setLength(query.offsetByCodePoints(query.length(), -1));
        scroll = 0;
        return true;
    }

    boolean clear() {
        if (query.isEmpty()) return false;
        query.setLength(0);
        scroll = 0;
        return true;
    }

    boolean scroll(double amount) {
        scroll = Math.max(0, scroll + (amount < 0 ? 1 : -1) * 2);
        return true;
    }

    boolean click(double mx, double my) {
        for (var hit : hits) if (hit.run != null && hit.has(mx, my)) { hit.run.run(); return true; }
        return false;
    }

    private static int argb(int rgb) { return rgb | 0xFF000000; }
    private static int alpha(int rgb, int a) { return (a << 24) | (rgb & 0xFFFFFF); }

    private String name(Host host, String id) { return names.computeIfAbsent(id, host::itemName); }

    void draw(StatsCanvas c, Host host, int x, int y, int w, int h, int mx, int my) {
        hits.clear();
        c.box(x, y, w, h, argb(host.paper()), argb(host.line()));
        var stats = host.cells();
        boolean personal = host.playerName() != null && !showAll;
        int muted = argb(host.muted()), ink = argb(host.ink());
        if (stats == null) { c.text(host.error().isEmpty() ? "Загрузка…" : host.error(), x + 10, y + 12, muted); return; }
        if (stats.matches() <= 0 || stats.cells().isEmpty()) {
            c.text("Пока нет сохранённых матчей с клетками", x + 10, y + 12, muted);
            return;
        }
        int pad = 8;
        // sort icons and search box on the right
        int bx = x + w - pad - 4 * 20 - 3 * 3;
        int sw = Math.clamp(w / 4, 70, 110), sx = bx - 6 - sw;
        if (personal) {
            String title = "Клетки Бинго · " + host.playerName() + " · " + stats.matches() + " мат.";
            c.text(c.fit(title, sx - 6 - (x + pad), 1f), x + pad, y + 8, ink);
        } else c.text("По " + stats.matches() + " " + matchesWord(stats.matches()), x + pad, y + 8, ink, 1.1f);
        Sort[] order = Sort.values();
        String[] tips = {"Чаще всего попадались", "Чаще всего выполнены", "Чаще всего не выполнены", "По названию"};
        for (int i = 0; i < 4; i++) {
            int ix = bx + i * 23;
            boolean on = sort == order[i];
            c.box(ix, y + 5, 20, 14, on ? alpha(host.accent(), 0x55) : argb(host.card()), on ? argb(host.accent()) : argb(host.line()));
            icon(c, i, ix + 5, y + 8, on ? ink : muted, argb(host.accent()));
            final var target = order[i];
            hits.add(new Hit(ix, y + 5, 20, 14, () -> { sort = target; scroll = 0; }, tips[i]));
        }
        c.box(sx, y + 5, sw, 14, argb(host.card()), argb(host.line()));
        String shown = query.isEmpty() ? "Поиск по названию" : query.toString();
        float ss = Math.min(1f, (sw - 8) / (float) Math.max(1, c.width(shown, 1f)));
        c.text(shown, sx + 4, y + 8, query.isEmpty() ? alpha(host.muted(), 0x99) : ink, ss);
        c.fill(x + 4, y + 22, x + w - 4, y + 23, argb(host.line()));
        int listTop = y + 26;
        if (personal || host.playerName() != null) {
            int cy = y + 26, cx = x + pad;
            if (personal) {
                String[] labels = {"Все", "Закрывал", "Ни разу не закрыл"};
                for (int i = 0; i < 3; i++) {
                    int cwid = c.width(labels[i], 0.9f) + 10;
                    boolean on = filter == Filter.values()[i];
                    c.box(cx, cy, cwid, 14, on ? alpha(host.accent(), 0x55) : argb(host.card()), on ? argb(host.accent()) : argb(host.line()));
                    c.text(labels[i], cx + 5, cy + 3, on ? ink : muted, 0.9f);
                    final var f = Filter.values()[i];
                    hits.add(new Hit(cx, cy, cwid, 14, () -> { filter = f; scroll = 0; }, null));
                    cx += cwid + 4;
                }
            }
            String btn = personal ? "Все игроки" : "Только " + host.playerName();
            btn = c.fit(btn, Math.max(40, w / 3), 0.9f);
            int bw = c.width(btn, 0.9f) + 10, bxx = x + w - pad - 6 - bw;
            c.box(bxx, cy, bw, 14, argb(host.card()), argb(host.line()));
            c.text(btn, bxx + 5, cy + 3, ink, 0.9f);
            hits.add(new Hit(bxx, cy, bw, 14, () -> { showAll = personal; scroll = 0; }, null));
            listTop = y + 44;
        }

        // rows
        var rows = new ArrayList<ItogiData.CellStat>();
        String q = query.toString().toLowerCase(Locale.ROOT);
        for (var cell : stats.cells()) {
            if (personal && (filter == Filter.CLOSED ? cell.closedSelf() == 0 : filter == Filter.NEVER && cell.closedSelf() > 0)) continue;
            if (q.isEmpty() || name(host, cell.item()).toLowerCase(Locale.ROOT).contains(q)) rows.add(cell);
        }
        rows.sort((a, b) -> switch (sort) {
            case APPEARED -> Integer.compare(b.appeared(), a.appeared());
            case COMPLETED -> personal ? Integer.compare(b.closedSelf(), a.closedSelf()) : Integer.compare(b.completed(), a.completed());
            case MISSED -> Integer.compare(b.missed(), a.missed());
            case NAME -> RU.compare(name(host, a.item()), name(host, b.item()));
        });
        int top = listTop, bottom = y + h - 4;
        visibleRows = Math.max(1, (bottom - top) / ROW);
        scroll = Math.clamp(scroll, 0, Math.max(0, rows.size() - visibleRows));
        if (rows.isEmpty()) c.text("Ничего не найдено", x + pad, top + 4, muted);
        int right = x + w - pad - 6;
        int timeW = 40, barW = Math.clamp(w / 10, 30, 48), pctW = 24, colW = Math.clamp(w / 10, 30, 46);
        int timeX = right - timeW, barX = timeX - barW - pctW - 6, colsX = barX - 3 * colW - 6, nameW = colsX - (x + pad + 22) - 4;
        if (personal) { colsX = right - timeW - 4 * colW - 4; nameW = colsX - (x + pad + 22) - 4; }
        for (int i = 0; i < visibleRows && scroll + i < rows.size(); i++) {
            var cell = rows.get(scroll + i);
            int ry = top + i * ROW;
            if (i % 2 == 0) c.fill(x + 3, ry, x + w - 3, ry + ROW - 1, alpha(host.line(), 0x48));
            c.fill(x + 3, ry + ROW - 1, x + w - 3, ry + ROW, alpha(host.line(), 0x90));
            c.item(cell.item(), x + pad, ry + 7, 16);
            String nm = name(host, cell.item());
            if (personal) nm = c.fit(nm, nameW, 1f);
            float fit = nameW / (float) Math.max(1, c.width(nm, 1f));
            int space = nm.lastIndexOf(' ');
            if (fit < 0.8f && space > 0) {
                String a = nm.substring(0, space), b = nm.substring(space + 1);
                c.text(a, x + pad + 22, ry + 3, ink, Math.min(0.9f, nameW / (float) Math.max(1, c.width(a, 1f))));
                c.text(b, x + pad + 22, ry + 11, ink, Math.min(0.9f, nameW / (float) Math.max(1, c.width(b, 1f))));
            } else c.text(nm, x + pad + 22, ry + 6, ink, Math.min(1f, fit));
            if (personal) {
                count(c, "Попадалась", cell.appeared(), colsX, ry, colW, ink, muted);
                count(c, "Закрыл", cell.closedSelf(), colsX + colW, ry, colW, argb(host.accent()), muted);
                count(c, "Команда", cell.closedTeam(), colsX + 2 * colW, ry, colW, ink, muted);
                count(c, "Не закрыл", cell.missed(), colsX + 3 * colW, ry, colW, ink, muted);
                String pavg = cell.avgT() < 0 ? "-" : "≈ " + StatsFormat.duration(cell.avgT());
                c.text(c.fit("Ср. время", timeW, 0.8f), right - timeW, ry + 6, muted, 0.8f);
                c.text(pavg, right - c.width(pavg, 0.9f), ry + 15, ink, 0.9f);
                continue;
            }
            if (cell.topPlayer() != null && !cell.topPlayer().isEmpty()) {
                String top1 = "чаще всех: " + cell.topPlayer() + " ×" + cell.topCount();
                c.text(top1, x + pad + 22, ry + 20, muted, Math.max(0.5f, Math.min(0.8f, nameW / (float) Math.max(1, c.width(top1, 1f)))));
            }
            count(c, "Попалась", cell.appeared(), colsX, ry, colW, ink, muted);
            count(c, "Готово", cell.completed(), colsX + colW, ry, colW, argb(host.accent()), muted);
            count(c, "Не готово", cell.missed(), colsX + 2 * colW, ry, colW, ink, muted);
            double share = cell.appeared() > 0 ? (double) cell.completed() / cell.appeared() : 0;
            c.fill(barX, ry + 12, barX + barW, ry + 17, argb(host.line()));
            c.fill(barX, ry + 12, barX + (int) Math.round(barW * share), ry + 17, argb(host.accent()));
            c.text(Math.round(share * 100) + "%", barX + barW + 4, ry + 11, ink, 0.9f);
            String avg = cell.avgT() < 0 ? "-" : "≈ " + StatsFormat.duration(cell.avgT());
            c.text(avg, right - c.width(avg, 0.9f), ry + 11, muted, 0.9f);
        }
        if (rows.size() > visibleRows) {
            int trackH = bottom - top, thumb = Math.max(8, trackH * visibleRows / rows.size());
            int ty = top + (trackH - thumb) * scroll / Math.max(1, rows.size() - visibleRows);
            c.fill(x + w - 5, top, x + w - 3, bottom, alpha(host.line(), 0x80));
            c.fill(x + w - 5, ty, x + w - 3, ty + thumb, argb(host.accent()));
        }
        for (var hit : hits) if (hit.tip != null && hit.has(mx, my)) { host.tooltip(hit.tip); break; }
    }

    private void count(StatsCanvas c, String caption, int value, int x, int y, int w, int color, int muted) {
        float cs = Math.min(0.8f, (w - 3) / (float) Math.max(1, c.width(caption, 1f)));
        c.text(caption, x, y + 6, muted, cs);
        c.text(Integer.toString(value), x, y + 15, color, 1.1f);
    }

    private static String matchesWord(int n) {
        int m10 = n % 10, m100 = n % 100;
        return m10 == 1 && m100 != 11 ? "матчу" : "матчам";
    }

    /** 0 = bars (appeared), 1 = check (completed), 2 = cross (missed), 3 = letter А (name). */
    private static void icon(StatsCanvas c, int kind, int x, int y, int col, int accent) {
        switch (kind) {
            case 0 -> { c.fill(x, y + 5, x + 2, y + 8, col); c.fill(x + 3, y + 3, x + 5, y + 8, col); c.fill(x + 6, y, x + 8, y + 8, col); }
            case 1 -> { for (int k = 0; k < 3; k++) c.fill(x + k, y + 4 + k, x + k + 1, y + 5 + k, col);
                for (int k = 0; k < 5; k++) c.fill(x + 3 + k, y + 6 - k, x + 4 + k, y + 7 - k, col); }
            case 2 -> { for (int k = 0; k < 7; k++) { c.fill(x + k, y + k, x + k + 1, y + k + 1, col); c.fill(x + 6 - k, y + k, x + 7 - k, y + k + 1, col); } }
            default -> c.text("А", x, y, col, 0.9f);
        }
    }
}
