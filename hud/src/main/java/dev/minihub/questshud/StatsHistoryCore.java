package dev.minihub.questshud;

import dev.minihub.questwire.ItogiData;
import java.util.ArrayList;
import java.util.List;

/** Layout and state of the history tab (idea 7), written against {@link StatsCanvas}. {@link HistoryPanel} adapts it. */
final class StatsHistoryCore {
    interface Host {
        ItogiData.Index index();
        String error();
        /** Open the match as a history match page. */
        void open(String matchId);
        String currentMatchId();
        void tooltip(String text);
        int ink();
        int muted();
        int accent();
        int card();
        int line();
        int paper();
        /** Night theme: the current match row gets the night pages' gold left bar. */
        default boolean night() { return false; }
    }

    private record Hit(int x, int y, int w, int h, Runnable run, String tip) {
        boolean has(double mx, double my) { return mx >= x && my >= y && mx < x + w && my < y + h; }
    }

    private boolean mineOnly;
    private int page;
    private final List<Hit> hits = new ArrayList<>();

    void reset() { page = 0; }

    boolean click(double mx, double my) {
        for (var hit : hits) if (hit.has(mx, my)) { hit.run.run(); return true; }
        return false;
    }

    boolean scroll(double amount) { page = Math.max(0, page + (amount < 0 ? 1 : -1)); return true; }

    private static int argb(int rgb) { return rgb | 0xFF000000; }
    private static int alpha(int rgb, int a) { return (a << 24) | (rgb & 0xFFFFFF); }

    void draw(StatsCanvas c, Host host, int x, int y, int w, int h, int mx, int my) {
        hits.clear();
        int footer = 14;
        c.box(x, y, w, h - footer, argb(host.paper()), argb(host.line()));
        c.fill(x, y + h - footer + 2, x + w, y + h - footer + 3, argb(host.line()));
        var index = host.index();
        if (index == null) {
            String err = host.error();
            c.text(err.isEmpty() ? "Загрузка…" : err, x + 10, y + 12, argb(host.muted()));
            return;
        }
        var rows = new ArrayList<ItogiData.Header>();
        for (var m : index.matches()) if (!mineOnly || m.mine()) rows.add(m);
        rows.sort((l, r) -> Long.compare(r.startedAt(), l.startedAt()));
        int pad = 8;
        int cDate = x + pad, cDur = x + pad + Math.round(w * 0.18f), cGoal = x + pad + Math.round(w * 0.32f),
            cWin = x + pad + Math.round(w * 0.55f), cPlayers = x + pad + Math.round(w * 0.77f);
        int headY = y + 7;
        int muted = argb(host.muted());
        c.text("Дата", cDate, headY, muted);
        c.text("Длит.", cDur, headY, muted);
        c.text("Цель", cGoal, headY, muted);
        c.text("Победа", cWin, headY, muted);
        c.text("Игроков", cPlayers, headY, muted);
        // filter icon "only mine" at the top right
        int fx = x + w - pad - 22;
        boolean on = mineOnly;
        c.box(fx, y + 3, 22, 14, on ? alpha(host.accent(), 0x55) : argb(host.card()), on ? argb(host.accent()) : argb(host.line()));
        int col = on ? argb(host.ink()) : muted;
        c.fill(fx + 8, y + 5, fx + 13, y + 8, col);
        c.fill(fx + 6, y + 9, fx + 15, y + 14, col);
        hits.add(new Hit(fx, y + 3, 22, 14, () -> { mineOnly = !mineOnly; page = 0; }, "Только мои матчи"));
        c.fill(x + 4, y + 19, x + w - 4, y + 20, argb(host.line()));

        int rowH = 15, listTop = y + 22, listBottom = y + h - footer - 16;
        int perPage = Math.max(1, (listBottom - listTop) / rowH);
        int pages = Math.max(1, (rows.size() + perPage - 1) / perPage);
        page = Math.clamp(page, 0, pages - 1);
        String current = host.currentMatchId();
        for (int i = 0; i < perPage && page * perPage + i < rows.size(); i++) {
            var m = rows.get(page * perPage + i);
            int ry = listTop + i * rowH;
            boolean now = m.id().equals(current);
            if (now && host.night()) {
                c.fill(x + 3, ry, x + w - 3, ry + rowH - 1, 0x1AFFFFFF);
                c.fill(x + 3, ry, x + 5, ry + rowH - 1, NightShell.GOLD);
            } else if (now) c.fill(x + 3, ry, x + w - 3, ry + rowH - 1, alpha(host.accent(), 0x40));
            c.fill(x + 4, ry + rowH - 1, x + w - 4, ry + rowH, alpha(host.line(), 0x80));
            int ty = ry + 3, gold = argb(host.ink());
            c.text(StatsFormat.date(m.startedAt()), cDate, ty, gold);
            c.text(StatsFormat.duration(m.durationSec()), cDur, ty, gold);
            c.text(c.fit(m.goal(), cWin - cGoal - 6, 1f), cGoal, ty, gold);
            boolean draw = m.winnerName() == null || m.winnerName().isEmpty();
            if (draw) c.text("Ничья", cWin, ty, gold);
            else {
                c.fill(cWin, ty, cWin + 8, ty + 8, argb(m.winnerColor()));
                c.text(c.fit(m.winnerName(), cPlayers - cWin - 16, 1f), cWin + 12, ty, gold);
            }
            c.text(Integer.toString(m.players()), cPlayers, ty, gold);
            String open = "Открыть";
            int bw = c.width(open) + 10, bx = x + w - pad - bw; // sized from the text so the label never overflows
            c.box(bx, ry + 1, bw, rowH - 3, argb(host.card()), argb(host.line()));
            c.text(open, bx + (bw - c.width(open)) / 2, ty, argb(host.ink()));
            String id = m.id();
            hits.add(new Hit(bx, ry + 1, bw, rowH - 3, () -> host.open(id), "Показать итоги этого матча"));
            // The whole row opens the match, not only the small button.
            hits.add(new Hit(x + 3, ry, w - 6, rowH - 1, () -> host.open(id), "Показать итоги этого матча"));
        }
        if (rows.isEmpty()) c.text(mineOnly && !index.matches().isEmpty() ? "Ваших матчей пока нет" : "Пока нет сохранённых матчей", x + pad, listTop + 4, muted);
        if (pages > 1) {
            int py = y + h - footer - 14;
            String label = (page + 1) + " / " + pages;
            int lw = c.width(label);
            int cx = x + w / 2;
            pager(c, host, cx - lw / 2 - 20, py, "<", page > 0, () -> page--);
            c.text(label, cx - lw / 2, py + 3, muted);
            pager(c, host, cx + lw / 2 + 6, py, ">", page < pages - 1, () -> page++);
        }
        int total = index.matches().size();
        String foot = "Хранится матчей · " + total + " из " + index.keep();
        c.text(foot, x + 6, y + h - 10, muted);
        for (var hit : hits) if (hit.has(mx, my)) { host.tooltip(hit.tip()); break; }
    }

    private void pager(StatsCanvas c, Host host, int x, int y, String label, boolean enabled, Runnable run) {
        c.box(x, y, 14, 12, argb(host.card()), argb(host.line()));
        c.text(label, x + (14 - c.width(label)) / 2, y + 2, enabled ? argb(host.ink()) : alpha(host.muted(), 0x66));
        if (enabled) hits.add(new Hit(x, y, 14, 12, run, null));
    }
}
