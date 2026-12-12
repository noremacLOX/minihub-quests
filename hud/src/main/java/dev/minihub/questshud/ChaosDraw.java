package dev.minihub.questshud;

import dev.minihub.questwire.ItogiData;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Layout of the sabotage and scan reveal (idea 13): three nomination boxes and a scrollable table. */
final class ChaosDraw {
    static final int ROW = 15;
    int scroll;
    private int tableTop, tableBottom, contentH;
    private List<Row> rows = List.of();

    record Row(int t, NominationsCore.Who who, NominationsCore.Who target, String what, boolean sab) {}
    private static final class Tally { int count; int coins; NominationsCore.Who who; }

    void reset() { scroll = 0; }

    static List<Row> rows(ItogiData.Match m, boolean teamMode) {
        List<Row> out = new ArrayList<>();
        for (var e : m.events()) {
            boolean sab = "SABOTAGE".equals(e.kind()), scan = "SCAN".equals(e.kind());
            if (!sab && !scan) continue;
            String what = clean(m, e, sab);
            out.add(new Row(e.t(), NominationsCore.who(m, e.actor(), teamMode),
                e.target() == null ? null : NominationsCore.who(m, e.target(), teamMode), what, sab));
        }
        out.sort(java.util.Comparator.comparingInt(Row::t));
        return out;
    }

    /** Server text is "Kostik · «Запрет крафта» · всем" or "Kostik нашёл: Пустыня": drop the actor and the "всем" tail. */
    private static String clean(ItogiData.Match m, ItogiData.Event e, boolean sab) {
        String t = e.text();
        if (t == null || t.isEmpty()) return sab ? "Пакость" : "Разведка";
        for (var p : m.players()) {
            if (!p.id().equals(e.actor())) continue;
            if (t.startsWith(p.name() + " · ")) t = t.substring(p.name().length() + 3);
            else if (t.startsWith(p.name() + " ")) t = t.substring(p.name().length() + 1);
        }
        if (t.endsWith(" · всем")) t = t.substring(0, t.length() - 7);
        int dot = t.lastIndexOf(" · ");
        if (sab && e.target() != null && dot > 0) {
            for (var p : m.players()) if (p.id().equals(e.target()) && t.substring(dot + 3).equals(p.name())) t = t.substring(0, dot);
        }
        return t.isEmpty() ? (sab ? "Пакость" : "Разведка") : t;
    }

    private static Tally best(Map<String, Tally> map) {
        Tally best = null;
        for (var t : map.values()) {
            if (best == null || t.count > best.count || (t.count == best.count && t.coins > best.coins)) best = t;
        }
        return best;
    }

    private static void bump(Map<String, Tally> map, NominationsCore.Who who, int coins) {
        var t = map.computeIfAbsent(who.key(), k -> new Tally());
        t.who = who;
        t.count++;
        t.coins += coins;
    }

    void draw(NominationCanvas c, ItogiData.Match m, boolean teamMode, int x, int y, int w, int h) {
        if (m == null) { c.text("Загрузка…", x + 10, y + 10, c.muted()); return; }
        int pad = 8, gap = 6;
        rows = rows(m, teamMode);
        Map<String, Tally> villains = new LinkedHashMap<>(), victims = new HashMap<>(), scouts = new HashMap<>();
        for (var e : m.events()) {
            if ("SABOTAGE".equals(e.kind())) {
                bump(villains, NominationsCore.who(m, e.actor(), teamMode), e.coins());
                if (e.target() != null) bump(victims, NominationsCore.who(m, e.target(), teamMode), e.coins());
            } else if ("SCAN".equals(e.kind())) {
                bump(scouts, NominationsCore.who(m, e.actor(), teamMode), e.coins());
            }
        }
        if (rows.isEmpty()) {
            c.text("В этом матче никто не пакостил", x + pad, y + pad + 4, c.muted());
            return;
        }
        int bw = (w - pad * 2 - gap * 2) / 3;
        String[][] t = {boxText(villains, 0), boxText(victims, 1), boxText(scouts, 2)};
        String[] titles = {"Главный вредитель", "Главная жертва", "Разведчик"};
        String[] icons = {"minecraft:fire_charge", "minecraft:target", "minecraft:spyglass"};
        Tally[] best = {best(villains), best(victims), best(scouts)};
        int bh = 0;
        for (int i = 0; i < 3; i++) bh = Math.max(bh, NominationsDraw.cardHeight(c, titles[i], t[i][0], t[i][1], bw));
        for (int i = 0; i < 3; i++) {
            NominationsDraw.card(c, icons[i], titles[i], t[i][0], best[i] == null ? 0 : best[i].who.color(), t[i][1],
                x + pad + (bw + gap) * i, y + pad, bw, bh);
        }

        int tx = x + pad, tw = w - pad * 2;
        int hy = y + pad + bh + 8;
        int[] col = columns(tw);
        String[] head = {"Кто", "Кому", "Что", "Когда"};
        for (int i = 0; i < 4; i++) {
            int cx = tx + col[i];
            c.text(head[i], i == 3 ? tx + tw - c.width(head[i]) : cx, hy, c.muted());
        }
        tableTop = hy + 12;
        tableBottom = y + h - pad;
        c.fill(tx, tableTop - 2, tx + tw, tableTop - 1, c.line());
        contentH = rows.size() * ROW;
        int view = tableBottom - tableTop;
        scroll = Math.max(0, Math.min(scroll, Math.max(0, contentH - view)));
        c.clip(tx, tableTop, tx + tw, tableBottom);
        for (int i = 0; i < rows.size(); i++) {
            int ry = tableTop + i * ROW - scroll;
            if (ry + ROW < tableTop || ry > tableBottom) continue;
            var r = rows.get(i);
            int ty = ry + 3;
            c.text(c.fit(r.who().name(), col[1] - col[0] - 4), tx + col[0], ty, r.who().color() | 0xFF000000);
            String target = r.target() == null ? (r.what().isEmpty() || !r.sab() ? "-" : "всем") : r.target().name();
            c.text(c.fit(target, col[2] - col[1] - 4), tx + col[1], ty, r.target() == null ? c.muted() : r.target().color() | 0xFF000000);
            c.text(c.fit(r.what(), col[3] - col[2] - 4), tx + col[2], ty, c.ink());
            String when = NominationsCore.clock(r.t());
            c.text(when, tx + tw - c.width(when) - (contentH > view ? 4 : 0), ty, c.ink());
            c.fill(tx, ry + ROW - 1, tx + tw, ry + ROW, c.line());
        }
        c.unclip();
        if (contentH > view) {
            int th = Math.max(12, view * view / contentH);
            int ty = tableTop + (view - th) * scroll / Math.max(1, contentH - view);
            c.fill(tx + tw - 2, ty, tx + tw, ty + th, c.muted());
        }
    }

    private static int[] columns(int tw) {
        return new int[]{0, tw * 22 / 100, tw * 44 / 100, tw * 86 / 100};
    }

    private static String[] boxText(Map<String, Tally> map, int kind) {
        Tally t = best(map);
        if (t == null) return new String[]{"-", ""};
        String val = switch (kind) {
            case 0 -> t.count + " " + NominationsCore.plural(t.count, "пакость", "пакости", "пакостей") + " · " + t.coins + " "
                + NominationsCore.plural(t.coins, "монета", "монеты", "монет");
            case 1 -> t.count + " " + NominationsCore.plural(t.count, "раз", "раза", "раз");
            default -> t.count + " " + NominationsCore.plural(t.count, "разведка", "разведки", "разведок");
        };
        return new String[]{t.who.name(), val};
    }

    boolean scroll(double mx, double my, double amount, int x, int y, int w, int h) {
        if (my < tableTop || my > tableBottom || contentH <= tableBottom - tableTop) return false;
        scroll = Math.max(0, Math.min(scroll - (int) Math.signum(amount) * ROW * 2, contentH - (tableBottom - tableTop)));
        return true;
    }

    String hover(int tx, int tw, int mx, int my) {
        if (my < tableTop || my >= tableBottom || mx < tx || mx >= tx + tw) return null;
        int i = (my - tableTop + scroll) / ROW;
        if (i < 0 || i >= rows.size()) return null;
        var r = rows.get(i);
        return NominationsCore.clock(r.t()) + " · " + r.who().name() + (r.target() == null ? "" : " -> " + r.target().name()) + " · " + r.what();
    }
}
