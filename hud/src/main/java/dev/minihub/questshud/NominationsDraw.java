package dev.minihub.questshud;

import dev.minihub.questwire.ItogiData;
import java.util.ArrayList;
import java.util.List;

/** Layout of the podium and nomination cards (idea 10). Text wraps instead of being cut. */
final class NominationsDraw {
    private NominationsDraw() {}

    static void draw(NominationCanvas c, ItogiData.Match m, boolean teamMode, int x, int y, int w, int h) {
        if (m == null) { c.text("Загрузка…", x + 10, y + 10, c.muted()); return; }
        var all = NominationsCore.entries(m, teamMode);
        var podium = NominationsCore.podium(all);
        var noms = NominationsCore.nominations(all, (kind, id) -> kind.equals("mob") ? c.entityName(id) : c.itemName(id));
        int pad = 8, gap = 6;
        int cw = (w - pad * 2 - gap * 3) / 4;
        int rows = (noms.size() + 3) / 4;
        int[] rowH = new int[rows];
        for (int i = 0; i < noms.size(); i++) {
            var n = noms.get(i);
            rowH[i / 4] = Math.max(rowH[i / 4], cardHeight(c, n.title(), NominationsCore.names(n.winners()), n.value(), cw));
        }
        int cardsH = 0;
        for (int r = 0; r < rows; r++) cardsH += rowH[r] + (r > 0 ? gap : 0);
        int podiumH = h - cardsH - pad * 3;
        drawPodium(c, podium, x + pad, y + pad, w - pad * 2, Math.max(60, podiumH));
        int cy = y + h - pad - cardsH;
        for (int r = 0; r < rows; r++) {
            for (int i = r * 4; i < Math.min(noms.size(), r * 4 + 4); i++) {
                var n = noms.get(i);
                card(c, n.icon(), n.title(), NominationsCore.names(n.winners()), 0, n.value(), x + pad + (i % 4) * (cw + gap), cy, cw, rowH[r]);
            }
            cy += rowH[r] + gap;
        }
        if (noms.isEmpty() && podium.isEmpty()) c.text("В этом матче нечего показать", x + pad, y + pad, c.muted());
    }

    private static void drawPodium(NominationCanvas c, List<NominationsCore.Entry> podium, int x, int y, int w, int h) {
        if (podium.isEmpty()) return;
        int head = Math.max(20, Math.min(34, h / 5));
        int colW = Math.min(120, w / 3 - 6);
        int baseY = y + h;
        int room = h - head - 22; // above the pedestal: head + name
        int[] heights = {room * 100 / 100, room * 72 / 100, room * 52 / 100};
        int[] order = {1, 0, 2};
        int centre = x + w / 2;
        for (int slot = 0; slot < 3; slot++) {
            int idx = order[slot];
            if (idx >= podium.size()) continue;
            var e = podium.get(idx);
            int ph = Math.max(16, heights[idx]);
            int px = centre - colW / 2 + (slot - 1) * (colW + 6);
            c.frame(px, baseY - ph, colW, ph, c.card(), c.line());
            String place = Integer.toString(idx + 1);
            c.text(place, px + (colW - c.width(place)) / 2, baseY - ph + Math.min(8, ph / 4), c.accent());
            int hx = px + (colW - head) / 2;
            int hy = baseY - ph - head - 14;
            c.fill(hx - 1, hy - 1, hx + head + 1, hy + head + 1, 0xFF000000);
            if (e.head() != null) c.head(e.head(), hx, hy, head);
            else c.fill(hx, hy, hx + head, hy + head, e.color() | 0xFF000000);
            String name = c.width(e.name()) <= colW + 10 ? e.name() : c.fit(e.name(), colW + 10);
            c.text(name, px + (colW - c.width(name)) / 2, hy + head + 3, c.ink());
        }
    }

    /** Greedy word wrap; a single long word is split by characters. */
    static List<String> wrap(NominationCanvas c, String text, int room) {
        List<String> out = new ArrayList<>();
        String cur = "";
        for (String word : text.split(" ")) {
            String trial = cur.isEmpty() ? word : cur + " " + word;
            if (c.width(trial) <= room) { cur = trial; continue; }
            if (!cur.isEmpty()) out.add(cur);
            cur = word;
            while (c.width(cur) > room && cur.length() > 1) {
                int n = cur.length() - 1;
                while (n > 1 && c.width(cur.substring(0, n)) > room) n--;
                out.add(cur.substring(0, n));
                cur = cur.substring(n);
            }
        }
        if (!cur.isEmpty()) out.add(cur);
        return out;
    }

    private static int bodyLines(NominationCanvas c, String name, String value, int room, List<String> out) {
        String joined = name + (value.isEmpty() ? "" : " · " + value);
        List<String> l = new ArrayList<>();
        if (c.width(joined) <= room) l.add(joined);
        else { l.addAll(wrap(c, name, room)); if (!value.isEmpty()) l.addAll(wrap(c, value, room)); }
        if (out != null) out.addAll(l);
        return l.size();
    }

    static int cardHeight(NominationCanvas c, String title, String name, String value, int w) {
        int room = w - 24;
        return 6 + wrap(c, title, room).size() * 10 + bodyLines(c, name, value, room, null) * 10 + 2;
    }

    /** Shared by the nomination cards and the chaos boxes. nameColor 0 = plain ink. */
    static void card(NominationCanvas c, String icon, String title, String name, int nameColor, String value, int x, int y, int w, int h) {
        c.frame(x, y, w, h, c.card(), c.line());
        c.icon(icon, x + 3, y + 5);
        int tx = x + 22, room = w - 24, ty = y + 4;
        for (String l : wrap(c, title, room)) { c.text(l, tx, ty, c.accent()); ty += 10; }
        List<String> lines = new ArrayList<>();
        bodyLines(c, name, value, room, lines);
        int nc = nameColor == 0 ? c.ink() : nameColor | 0xFF000000;
        for (int i = 0; i < lines.size(); i++) {
            String l = lines.get(i);
            if (i == 0 && l.startsWith(name) && nameColor != 0) {
                c.text(name, tx, ty, nc);
                c.text(l.substring(name.length()), tx + c.width(name), ty, c.ink());
            } else c.text(l, tx, ty, c.ink());
            ty += 10;
        }
    }
}
