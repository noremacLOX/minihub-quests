package dev.minihub.questshud;

import dev.minihub.questwire.ItogiData;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Layout of the race chart and event feed (idea 11). Keeps the last drawn geometry for hover and clicks. */
final class RaceDraw {
    private int plotX, plotY, plotW, plotH, maxT, maxCells;
    private int feedX, feedY, feedW, feedH, feedScroll, feedContent;
    private final List<int[]> feedHits = new ArrayList<>(); // y1, y2, t
    private final List<float[]> points = new ArrayList<>(); // px, py, t, lineIndex

    record Line(ItogiData.Team team, String name, int color, List<ItogiData.TeamPoint> pts) {}
    record Item(int t, String text, int color, String prefix) {}

    void reset() { feedScroll = 0; }

    static List<Line> lines(ItogiData.Match m) {
        Map<String, List<ItogiData.TeamPoint>> by = new HashMap<>();
        for (var p : m.race()) by.computeIfAbsent(p.teamId(), k -> new ArrayList<>()).add(p);
        List<Line> out = new ArrayList<>();
        for (var e : by.entrySet()) {
            ItogiData.Team team = null;
            for (var t : m.teams()) if (t.id().equals(e.getKey())) team = t;
            var pts = e.getValue();
            pts.sort(Comparator.comparingInt(ItogiData.TeamPoint::t));
            out.add(new Line(team, team == null ? e.getKey() : team.name(),
                team == null ? ItogiData.PALETTE[out.size() % ItogiData.PALETTE.length] : team.color(), pts));
        }
        out.sort(Comparator.comparing(Line::name));
        return out;
    }

    /** Notable moments: first cell of each team, first entry into each dimension, lead changes, first death, finish. */
    static List<Item> feed(NominationCanvas c, ItogiData.Match m) {
        List<Item> out = new ArrayList<>();
        Set<String> teamsSeen = new HashSet<>(), dims = new HashSet<>();
        boolean death = false;
        var events = new ArrayList<>(m.events());
        events.sort(Comparator.comparingInt(ItogiData.Event::t));
        for (var e : events) {
            NominationsCore.Who who = NominationsCore.who(m, e.actor(), true);
            if (who.key().isEmpty() || who.name().equals("?")) who = NominationsCore.who(m, e.actor(), false);
            boolean keep = switch (e.kind()) {
                case "CELL" -> teamsSeen.add(who.key());
                case "DIMENSION" -> e.text() != null && e.text().contains("первый") && dims.add(e.item() == null ? "" : e.item());
                case "LEAD", "FINISH", "JOIN", "LEAVE" -> true;
                case "DEATH" -> !death && (death = true);
                default -> false;
            };
            if (!keep) continue;
            String text = e.text() == null ? "" : e.text();
            if ("JOIN".equals(e.kind()) || "LEAVE".equals(e.kind())) {
                var pw = NominationsCore.who(m, e.actor(), false);
                String teamId = "";
                for (var p : m.players()) if (p.id().equals(e.actor())) teamId = p.teamId();
                int col = pw.color();
                for (var t : m.teams()) if (t.id().equals(teamId)) col = t.color();
                out.add(new Item(e.t(), pw.name() + (NominationsCore.lateJoin(e) ? " присоединился" : "LEAVE".equals(e.kind()) ? " вышел" : " вернулся"), col, pw.name()));
                continue;
            }
            if ("CELL".equals(e.kind()) && e.item() != null && !e.item().isEmpty()) {
                String actor = actorName(m, e);
                text = actor + " взял " + c.itemName(e.item());
            }
            if (text.isEmpty()) continue;
            String prefix = text.startsWith(who.name()) ? who.name() : "";
            if (prefix.isEmpty()) {
                for (var t : m.teams()) if (text.startsWith(t.name())) { prefix = t.name(); who = new NominationsCore.Who(t.id(), t.name(), t.color()); }
            }
            out.add(new Item(e.t(), text, who.color(), prefix));
        }
        return out;
    }

    private static String actorName(ItogiData.Match m, ItogiData.Event e) {
        for (var p : m.players()) if (p.id().equals(e.actor())) return p.name();
        return "Кто-то";
    }

    private static int niceStep(int range, int target) {
        int[] steps = {1, 2, 5, 10, 20, 30, 60, 120, 300, 600, 900, 1200, 1800, 3600};
        for (int s : steps) if (range / s <= target) return s;
        return 3600;
    }

    void draw(NominationCanvas c, ItogiData.Match m, int x, int y, int w, int h, int mx, int my) {
        if (m == null) { c.text("Загрузка…", x + 10, y + 10, c.muted()); return; }
        var lines = lines(m);
        int pad = 8, gap = 6, footer = 14;
        int chartW = w * 64 / 100 - pad;
        int pxl = x + pad, pyt = y + pad, pw = chartW, ph = h - pad * 2 - footer;
        c.frame(pxl, pyt, pw, ph, c.paper(), c.line());
        plotX = pxl + 24; plotY = pyt + 18; plotW = pw - 24 - 8; plotH = ph - 18 - 14;
        maxT = Math.max(1, m.durationSec());
        for (var l : lines) for (var p : l.pts()) { maxT = Math.max(maxT, p.t()); }
        maxCells = 1;
        for (var l : lines) for (var p : l.pts()) maxCells = Math.max(maxCells, p.cells());
        int yMax = Math.max(1, maxCells);
        int yStep = niceStep(yMax, 5);
        yMax = (yMax + yStep - 1) / yStep * yStep;
        maxCells = yMax;

        c.text("клетки", pxl + 4, pyt + 3, c.muted());
        for (int v = 0; v <= yMax; v += yStep) {
            int gy = plotY + plotH - plotH * v / yMax;
            c.fill(plotX, gy, plotX + plotW, gy + 1, c.line());
            String s = Integer.toString(v);
            c.text(s, plotX - 3 - c.width(s), gy - 4, c.muted());
        }
        int xStep = niceStep(maxT, 8);
        for (int t = 0; t <= maxT; t += xStep) {
            int gx = plotX + plotW * t / maxT;
            c.fill(gx, plotY, gx + 1, plotY + plotH, c.line());
        }
        String end = NominationsCore.clock(maxT);
        c.text(end, plotX + plotW - c.width(end), plotY + plotH + 3, c.muted());
        c.text("00:00", plotX, plotY + plotH + 3, c.muted());

        points.clear();
        c.clip(plotX - 2, plotY - 2, plotX + plotW + 3, plotY + plotH + 3);
        for (int li = 0; li < lines.size(); li++) {
            var l = lines.get(li);
            int col = l.color() | 0xFF000000;
            int lx = -1, ly = -1;
            for (var p : l.pts()) {
                int px = plotX + plotW * p.t() / maxT;
                int py = plotY + plotH - plotH * p.cells() / yMax;
                if (lx >= 0) c.stroke(lx, ly, px, py, col, 2);
                points.add(new float[]{px, py, p.t(), li, p.cells()});
                lx = px; ly = py;
            }
            // flat tail up to the end of the match
            if (lx >= 0 && lx < plotX + plotW) c.stroke(lx, ly, plotX + plotW, ly, col, 2);
        }
        c.unclip();

        float[] near = nearest(mx, my, 10);
        if (near != null) {
            var l = lines.get((int) near[3]);
            c.fill((int) near[0] - 3, (int) near[1] - 3, (int) near[0] + 4, (int) near[1] + 4, 0xFFFFFFFF);
            c.fill((int) near[0] - 2, (int) near[1] - 2, (int) near[0] + 3, (int) near[1] + 3, l.color() | 0xFF000000);
            String tip = NominationsCore.clock((int) near[2]) + " · " + l.name() + " · " + (int) near[4] + " "
                + NominationsCore.plural((int) near[4], "клетка", "клетки", "клеток");
            int tw = c.width(tip) + 8, th = 13;
            int tx = (int) near[0] + 8, ty = (int) near[1] - th - 6;
            if (tx + tw > pxl + pw - 2) tx = (int) near[0] - 8 - tw;
            tx = Math.max(pxl + 2, tx);
            if (ty < pyt + 2) ty = (int) near[1] + 8;
            c.frame(tx, ty, tw, th, 0xFF100810, c.line());
            c.text(tip, tx + 4, ty + 3, 0xFFFFFFFF);
        }
        c.text("Клик по точке графика · перемотать карту к этому моменту", pxl, y + h - pad - 8 + 2, c.muted());

        drawFeed(c, m, x + pad + chartW + gap, y + pad, w - pad * 2 - chartW - gap, h - pad * 2 - footer, mx, my);
    }

    private void drawFeed(NominationCanvas c, ItogiData.Match m, int x, int y, int w, int h, int mx, int my) {
        feedX = x; feedY = y; feedW = w; feedH = h;
        c.frame(x, y, w, h, c.paper(), c.line());
        c.text("Лента", x + 5, y + 4, c.accent());
        var items = feed(c, m);
        int top = y + 16;
        int tw = w - 10;
        c.clip(x + 1, top, x + w - 1, y + h - 1);
        feedHits.clear();
        int cy = top - feedScroll;
        for (var it : items) {
            String clock = NominationsCore.clock(it.t());
            int cx = x + 5, textX = cx + c.width(clock) + 4;
            List<String> wrapped = wrap(c, it.text(), tw - (textX - cx), tw);
            int hgt = Math.max(1, wrapped.size()) * 10 + 5;
            boolean over = mx >= x && mx < x + w && my >= Math.max(top, cy) && my < Math.min(y + h, cy + hgt);
            if (over) c.fill(x + 1, cy, x + w - 1, cy + hgt - 1, c.card());
            c.text(clock, cx, cy + 3, c.muted());
            for (int i = 0; i < wrapped.size(); i++) {
                String s = wrapped.get(i);
                int ly = cy + 3 + i * 10;
                if (i == 0 && !it.prefix().isEmpty() && s.startsWith(it.prefix())) {
                    c.text(it.prefix(), textX, ly, it.color() | 0xFF000000);
                    c.text(s.substring(it.prefix().length()), textX + c.width(it.prefix()), ly, c.ink());
                } else c.text(s, textX, ly, c.ink());
            }
            c.fill(x + 4, cy + hgt - 1, x + w - 4, cy + hgt, c.line());
            feedHits.add(new int[]{cy, cy + hgt, it.t()});
            cy += hgt;
        }
        c.unclip();
        feedContent = cy + feedScroll - top;
        if (items.isEmpty()) c.text("Пока тихо", x + 5, top + 2, c.muted());
        int view = h - 18;
        if (feedContent > view) {
            int th = Math.max(10, view * view / feedContent);
            int ty = top + (view - th) * feedScroll / Math.max(1, feedContent - view);
            c.fill(x + w - 3, ty, x + w - 1, ty + th, c.muted());
        }
    }

    private static List<String> wrap(NominationCanvas c, String text, int firstW, int fullW) {
        return NominationsDraw.wrap(c, text, firstW);
    }

    private float[] nearest(int mx, int my, int radius) {
        float[] best = null;
        float bd = radius * radius + 1;
        for (var p : points) {
            float dx = p[0] - mx, dy = p[1] - my, d = dx * dx + dy * dy;
            if (d < bd) { bd = d; best = p; }
        }
        return best;
    }

    /** Returns seconds to open on the map, or -1 when nothing was hit. */
    int clickAt(double mx, double my) {
        int fx = (int) mx, fy = (int) my;
        if (fx >= feedX && fx < feedX + feedW) {
            for (var h : feedHits) if (fy >= h[0] && fy < h[1] && fy >= feedY + 16 && fy < feedY + feedH) return h[2];
        }
        float[] near = nearest(fx, fy, 12);
        if (near != null) return (int) near[2];
        if (fx >= plotX && fx <= plotX + plotW && fy >= plotY && fy <= plotY + plotH) {
            return (int) ((long) (fx - plotX) * maxT / Math.max(1, plotW));
        }
        return -1;
    }

    boolean scroll(double mx, double my, double amount) {
        int view = feedH - 18;
        if (mx < feedX || mx >= feedX + feedW || my < feedY || my >= feedY + feedH || feedContent <= view) return false;
        feedScroll = Math.max(0, Math.min(feedScroll - (int) Math.signum(amount) * 20, feedContent - view));
        return true;
    }
}
