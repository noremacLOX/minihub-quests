package dev.minihub.questshud;

import com.mojang.blaze3d.platform.InputConstants;
import dev.minihub.questshud.BingoData.Snapshot;
import dev.minihub.questshud.BingoData.Team;
import dev.minihub.questshud.BingoData.Tile;
import dev.minihub.questshud.NightMatchPages.Kpi;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;

/**
 * "Карточка" (prototype V.card): KPI strip, filter chips, the big card of the own team (or a focused team) with capture
 * pips, the score list beside it and the "Как сделать" detail of the selected cell on the right.
 */
final class NightCardPage implements NightSections.Page {
    private static final String[] FILTERS = {"Все", "Не закрыты нами", "Почти линия", "У соперников"};
    private static final int GX = 9, GY = 103;
    private static final int SIDE_X = 229, SIDE_R = 345;
    private static final int HOW_TOP = 128, HOW_BOTTOM = 280;

    private final NightKit.Hits hits = new NightKit.Hits();
    private final NightSearch search = new NightSearch(() -> {});
    @Override public NightSearch search() { return search; }
    private int filter;
    /** Row-major index of the selected cell, -1 = pick a default on the next frame. */
    private int sel = -1;
    /** Team whose card is shown; null = the own team (or the leader for a player without a team). */
    private String viewKey;
    private int howScroll, howContent;
    private int cell, gap, n;

    @Override public String title() { return "Карточка"; }
    @Override public String icon() { return BingoTabs.ICON_CARD; }

    @Override public boolean available(NightSections.Host host) { return NightMatchPages.matchSnapshot() != null; }

    @Override
    public void reset(NightSections.Host host) {
        search.reset();
        String focus = NightSections.takeFocusTeam();
        int focusCell = NightSections.takeFocusCell();
        viewKey = focus;
        if (focusCell >= 0) sel = focusCell;
        howScroll = 0;
    }

    @Override
    public String hint(NightSections.Host host) {
        return "Стрелки · выбор клетки   R · справочник   Ctrl+F · поиск";
    }

    /** The shown team and whether it is the fallback leader card (player without a team). */
    private record View(Team team, Team mine, boolean leaderFallback) {}

    private View view(Snapshot s) {
        Team mine = s.mine();
        Team focus = viewKey == null ? null : s.team(viewKey);
        if (focus != null && (mine == null || !focus.key().equals(mine.key()))) return new View(focus, mine, false);
        if (mine != null) return new View(mine, mine, false);
        var ranked = NightMatchPages.ranked(s);
        return new View(ranked.isEmpty() ? null : ranked.get(0), null, true);
    }

    @Override
    public void extract(GuiGraphicsExtractor g, NightSections.Host host, int mx, int my, float tick) {
        hits.clear();
        var font = host.font();
        Snapshot s = NightMatchPages.matchSnapshot();
        if (s == null) {
            NightMatchPages.strip(g, font, List.of());
            NightKit.empty(g, font, "Карточка появится, когда начнётся матч", 0, NightKit.BODY_Y, 566, NightKit.BOTTOM - NightKit.BODY_Y);
            return;
        }
        View v = view(s);
        Team team = v.team();
        boolean lockout = NightMatchPages.lockout();
        strip(g, font, s, v, lockout);
        NightKit.split(g);
        if (team == null || team.tiles().isEmpty()) {
            NightKit.empty(g, font, "Карточка загружается…", NightKit.CX, NightKit.BODY_Y, NightKit.CR - NightKit.CX, NightKit.BOTTOM - NightKit.BODY_Y);
            NightKit.empty(g, font, "Выбери клетку на карточке", NightKit.DX, NightKit.BODY_Y, NightKit.DR - NightKit.DX, NightKit.BOTTOM - NightKit.BODY_Y);
            return;
        }
        Set<Integer> near = NightMatchPages.nearSet(team, lockout);
        chips(g, font, v, mx, my);
        n = Math.max(1, team.size());
        gap = 3;
        cell = Math.max(8, Math.min(40, Math.min((336 - (n - 1) * gap) / n, (219 - (n - 1) * gap) / n)));
        int count = Math.min(team.tiles().size(), n * n);
        if (sel < 0 || sel >= count) sel = defaultCell(team, count);
        Tile hover = null;
        for (int i = 0; i < count; i++) {
            Tile t = team.tiles().get(i);
            int x = GX + (i % n) * (cell + gap);
            int y = GY + (i / n) * (cell + gap);
            boolean over = NightMatchPages.inside(mx, my, x, y, cell, cell);
            drawCell(g, font, s, team, t, x, y, over, !matches(team, t, i, near, lockout)
                || !search.matches(t.hidden() ? "Скрытая клетка" : BingoDraw.plain(t.name())));
            if (over) hover = t;
            int index = i;
            hits.add(x, y, cell, cell, () -> { sel = index; howScroll = 0; });
        }
        // selection ring outside the cell (prototype outline 3 px, offset 1 px)
        int sx = GX + (sel % n) * (cell + gap), sy = GY + (sel / n) * (cell + gap);
        ring(g, sx - 2, sy - 2, cell + 4, cell + 4, 2, NightShell.GOLD);
        if (hover != null) {
            NightMatchPages.hand(g);
            host.tooltip(BingoDraw.tooltip(s, team, hover), mx, my);
        }
        side(g, font, s, v, mx, my);
        detail(g, host, font, s, team, team.tiles().get(sel), near.contains(sel), lockout, mx, my);
    }

    private static int defaultCell(Team team, int count) {
        for (int i = 0; i < count; i++) if (!team.has(team.tiles().get(i))) return i;
        return 0;
    }

    private static void ring(GuiGraphicsExtractor g, int x, int y, int w, int h, int t, int color) {
        g.fill(x, y, x + w, y + t, color);
        g.fill(x, y + h - t, x + w, y + h, color);
        g.fill(x, y + t, x + t, y + h - t, color);
        g.fill(x + w - t, y + t, x + w, y + h - t, color);
    }

    // ---- strip ----

    private void strip(GuiGraphicsExtractor g, Font font, Snapshot s, View v, boolean lockout) {
        List<Kpi> kpis = new ArrayList<>();
        boolean timed = s.remainingSec() != BingoBridge.NONE && s.remainingSec() >= 0;
        long sec = timed ? s.remainingSec() : s.ingameSec();
        kpis.add(new Kpi(timed ? "Осталось" : "Время", sec == BingoBridge.NONE ? "-" : NightKit.clock(sec), 0));
        Team team = v.team();
        int total = team == null ? 0 : Math.min(team.tiles().size(), team.size() * team.size());
        if (team == null) kpis.add(new Kpi("Ваши клетки", "нет команды", NightShell.MUTED));
        else if (v.leaderFallback()) kpis.add(new Kpi("Ваши клетки", "нет команды", NightShell.MUTED));
        else if (v.mine() == null || !team.key().equals(v.mine().key())) {
            kpis.add(new Kpi("Карточка команды " + NightMatchPages.teamName(team), team.items() + " / " + total,
                NightMatchPages.color(team), NightMatchPages.color(team)));
        } else kpis.add(new Kpi("Ваши клетки", team.items() + " / " + total, NightMatchPages.color(team)));
        var ranked = NightMatchPages.ranked(s);
        Team lead = ranked.isEmpty() ? null : ranked.get(0);
        if (lead == null) kpis.add(new Kpi("Впереди", "-", NightShell.MUTED));
        else kpis.add(new Kpi("Впереди", NightMatchPages.teamName(lead) + " · " + lead.items(), 0, NightMatchPages.color(lead)));
        kpis.add(goal(team, lockout));
        NightMatchPages.strip(g, font, kpis);
    }

    private static Kpi goal(Team team, boolean lockout) {
        var st = EngineClient.state();
        String goal = st == null ? "" : st.goal();
        String label = goal.isEmpty() ? "Цель" : "Цель · " + goal.toLowerCase(java.util.Locale.ROOT);
        if (team == null) return new Kpi(label, goal.isEmpty() ? "-" : goal, NightShell.MUTED);
        int total = Math.min(team.tiles().size(), team.size() * team.size());
        if (goal.equalsIgnoreCase("Вся карточка")) return new Kpi("Цель", team.items() + " из " + total, 0);
        if (goal.contains("клет")) return new Kpi(label, team.items() + " из " + goal.split(" ")[0], 0);
        int lines = 1;
        var m = java.util.regex.Pattern.compile("(\\d+)\\s*лин").matcher(goal);
        if (m.find()) {
            try { lines = Math.max(1, Integer.parseInt(m.group(1))); } catch (NumberFormatException ignored) {}
        }
        if (lines > 1) {
            if (team.lines() >= lines) return new Kpi(label, "Линии есть", NightShell.MINT);
            if (team.lines() > 0) return new Kpi(label, "линий " + team.lines() + " из " + lines, 0);
        }
        int need = NightMatchPages.lineNeed(team, lockout);
        return new Kpi(label, NightMatchPages.needText(need), need == 0 ? NightShell.MINT : 0);
    }

    // ---- chips ----

    private void chips(GuiGraphicsExtractor g, Font font, View v, int mx, int my) {
        int x = NightKit.CX;
        for (int i = 0; i < FILTERS.length; i++) {
            int w = NightKit.chipWidth(font, FILTERS[i]);
            boolean over = NightMatchPages.inside(mx, my, x, 84, w, 13);
            NightKit.chip(g, font, x, 84, FILTERS[i], filter == i, over);
            if (over) NightMatchPages.hand(g);
            int index = i;
            hits.add(x, 84, w, 13, () -> filter = index);
            x += w + 4;
        }
    }

    /** True when another team's card is open (the "Моя карточка" chip is shown in the score column). */
    private static boolean otherCard(View v) {
        return v.mine() != null && v.team() != null && !v.team().key().equals(v.mine().key());
    }

    private boolean matches(Team team, Tile t, int index, Set<Integer> near, boolean lockout) {
        boolean mine = team.has(t);
        return switch (filter) {
            case 1 -> !mine;
            case 2 -> near.contains(index);
            case 3 -> !mine && NightMatchPages.others(t, team);
            default -> true;
        };
    }

    // ---- cells ----

    private void drawCell(GuiGraphicsExtractor g, Font font, Snapshot s, Team team, Tile t, int x, int y, boolean over, boolean dim) {
        NightKit.tile(g, x, y, cell, cell, false, over, false);
        boolean mine = team.has(t);
        int tc = NightMatchPages.color(team);
        if (mine) {
            g.fill(x + 2, y + 2, x + cell - 2, y + cell - 2, BingoDraw.withAlpha(tc, 0x59));
            if (cell >= 16) ring(g, x + 2, y + 2, cell - 4, cell - 4, cell >= 24 ? 2 : 1, tc);
        }
        if (t.hidden()) {
            String q = "?";
            g.text(font, q, x + (cell - font.width(q)) / 2, y + (cell - 8) / 2, NightShell.MUTED, false);
        } else {
            int size = cell >= 32 ? 24 : Math.max(6, cell - 8);
            BingoDraw.icon(g, t, x + (cell - size) / 2, y + (cell - size) / 2, size);
        }
        if (t.locked() && !mine) NightKit.dim(g, x + 2, y + 2, cell - 4, cell - 4);
        // capture pips: one small square per team that closed the cell, in capture order
        List<String> keys = new ArrayList<>(t.captured());
        if (t.achieved() && !keys.contains(team.key())) keys.add(0, team.key());
        int px = x + 3;
        int py = y + cell - 7;
        int pw = cell >= 24 ? 5 : 3, ph = cell >= 24 ? 4 : 3;
        for (String key : keys) {
            if (px + pw + 1 > x + cell - 2) break;
            Team who = s.team(key);
            int color = who == null ? NightShell.MUTED : NightMatchPages.color(who);
            g.fill(px - 1, py - 1, px + pw + 1, py + ph + 1, NightShell.BLACK);
            g.fill(px, py, px + pw, py + ph, color);
            px += pw + 1;
        }
        if (dim) NightKit.dim(g, x, y, cell, cell);
    }

    // ---- score column ----

    private void side(GuiGraphicsExtractor g, Font font, Snapshot s, View v, int mx, int my) {
        int x = SIDE_X, w = SIDE_R - SIDE_X;
        NightShell.heading(g, font, "Счёт", x, GY, NightShell.MUTED);
        var ranked = NightMatchPages.ranked(s);
        int top = GY + 13;
        int noteY = NightKit.BOTTOM - 24;
        boolean other = otherCard(v);
        int cy = NightKit.BOTTOM - 40;
        int limit = other ? cy : noteY;
        if (other) {
            String label = "Моя карточка";
            int cw = NightKit.chipWidth(font, label);
            boolean over = NightMatchPages.inside(mx, my, x, cy, cw, 13);
            NightKit.chip(g, font, x, cy, label, false, over);
            if (over) NightMatchPages.hand(g);
            hits.add(x, cy, cw, 13, () -> { viewKey = null; sel = -1; howScroll = 0; });
        }
        int step = ranked.isEmpty() ? 22 : Math.max(16, Math.min(22, (limit - 4 - top) / ranked.size()));
        int y = top;
        for (Team t : ranked) {
            if (y + step > limit - 2) break;
            boolean shown = v.team() != null && t.key().equals(v.team().key());
            boolean over = NightMatchPages.inside(mx, my, x, y, w, step - 2);
            NightKit.row(g, x, y, w, step - 2, shown, over);
            NightKit.dot(g, x + 5, y + 3, 6, NightMatchPages.color(t));
            boolean me = v.mine() != null && t.key().equals(v.mine().key());
            String name = NightMatchPages.teamName(t) + (me ? " (вы)" : "");
            g.text(font, NightMatchPages.fit(font, name, w - 16), x + 14, y + 2, NightMatchPages.color(t), false);
            if (step >= 20) {
                NightMatchPages.scaled(g, font, t.items() + " кл. · " + t.lines() + " лин.", x + 14, y + 12, .8f, NightShell.MUTED);
            } else {
                String score = String.valueOf(t.items());
                NightMatchPages.rightText(g, font, score, x + w - 3, y + 2, NightShell.INK);
            }
            if (over && !shown) NightMatchPages.hand(g);
            String key = t.key();
            hits.add(x, y, w, step - 2, () -> {
                viewKey = v.mine() != null && key.equals(v.mine().key()) ? null : key;
                sel = -1;
                howScroll = 0;
            });
            y += step;
        }
        String note = v.leaderFallback() ? "Ты не в команде, показана карточка лидера" : "Квадратики внизу клетки это команды";
        NightKit.wrap(g, font, note, x, noteY, w, v.leaderFallback() ? NightShell.GOLD : NightShell.MUTED, 2);
    }

    // ---- detail ----

    private void detail(GuiGraphicsExtractor g, NightSections.Host host, Font font, Snapshot s, Team team, Tile t, boolean near,
            boolean lockout, int mx, int my) {
        int x = NightKit.DX, w = NightKit.DR - NightKit.DX;
        boolean mine = team.has(t);
        if (t.hidden()) {
            NightKit.title(g, font, "Скрытая клетка", x, 86, w, NightShell.INK);
            NightKit.wrap(g, font, "Клетка откроется, когда кто-то найдёт её предмет.", x, 100, w, NightShell.MUTED, 4);
            return;
        }
        BingoDraw.icon(g, t, x, 82, 16);
        NightKit.title(g, font, BingoDraw.plain(t.name()), x + 20, 86, w - 20, NightShell.INK);
        int y = 100;
        if (mine) {
            g.text(font, NightMatchPages.bold("Закрыта вами"), x, y, NightMatchPages.color(team), false);
        } else {
            List<String> keys = new ArrayList<>();
            for (String k : t.captured()) if (!k.equals(team.key()) && !keys.contains(k)) keys.add(k);
            if (keys.isEmpty()) g.text(font, NightMatchPages.bold("Ещё никто не закрыл"), x, y, NightShell.INK, false);
            else {
                String head = "Закрыли: ";
                g.text(font, head, x, y, NightShell.MUTED, false);
                int cx = x + font.width(head);
                for (int i = 0; i < keys.size(); i++) {
                    Team who = s.team(keys.get(i));
                    String name = (who == null ? keys.get(i) : NightMatchPages.teamName(who)) + (i < keys.size() - 1 ? ", " : "");
                    int room = x + w - cx;
                    if (room < 12) break;
                    String shown = NightMatchPages.fit(font, name, room);
                    g.text(font, shown, cx, y, who == null ? NightShell.INK : NightMatchPages.color(who), false);
                    cx += font.width(shown);
                }
            }
        }
        y += 11;
        if (!mine && (t.locked() || lockout && NightMatchPages.others(t, team))) {
            y = NightKit.wrap(g, font, "В «Захвате» эту клетку уже не взять.", x, y, w, NightShell.ROSE, 2);
        }
        int head = Math.max(116, y + 4);
        NightShell.heading(g, font, "Как сделать", x, head, NightShell.MUTED);
        int top = Math.max(HOW_TOP, head + 12);
        howto(g, font, t, x - 1, top, w + 2, HOW_BOTTOM);
        boolean guide = NightSections.page(NightSections.GUIDE) != null;
        if (guide) {
            boolean over = NightMatchPages.inside(mx, my, x, 286, w, 16);
            NightShell.button(g, font, x, 286, w, 16, "Где достать (R)", NightShell.Style.PLAIN, true, over);
            if (over) NightMatchPages.hand(g);
            hits.add(x, 286, w, 16, () -> openGuide(host, t));
        }
        if (near && !mine) NightKit.wrap(g, font, "Эта клетка приближает линию.", x, 306, w, NightShell.GOLD, 1);
    }

    private record Line(FormattedCharSequence text, int color, int height) {}

    private void howto(GuiGraphicsExtractor g, Font font, Tile t, int x, int top, int w, int bottom) {
        int iw = w - 6;
        List<Line> rows = new ArrayList<>();
        var entry = BingoCardPanel.entryFor(t);
        if (entry != null) {
            if (entry.goal() != null && !entry.goal().isBlank()) {
                for (var l : font.split(FormattedText.of(entry.goal()), iw)) rows.add(new Line(l, NightShell.INK, 10));
                rows.add(new Line(null, 0, 4));
            }
            var ways = entry.ways() == null ? List.<BingoHowto.Way>of() : entry.ways();
            for (var way : ways) {
                if (way.title() != null && !way.title().isBlank()) {
                    for (var l : font.split(FormattedText.of(way.title(), Style.EMPTY.withBold(true)), iw)) rows.add(new Line(l, NightShell.INK, 10));
                }
                if (way.text() != null && !way.text().isBlank()) {
                    for (var l : font.split(FormattedText.of(way.text()), iw)) rows.add(new Line(l, NightShell.MUTED, 10));
                }
                rows.add(new Line(null, 0, 4));
            }
            if (entry.tip() != null && !entry.tip().isBlank()) {
                for (var l : font.split(FormattedText.of(entry.tip(), Style.EMPTY.withItalic(true)), iw)) rows.add(new Line(l, NightShell.MUTED, 10));
            }
        } else {
            for (var lore : t.lore()) {
                String text = BingoDraw.plain(lore);
                if (text.isBlank()) continue;
                for (var l : font.split(FormattedText.of(text), iw)) rows.add(new Line(l, NightShell.MUTED, 10));
            }
            if (rows.isEmpty()) {
                for (var l : font.split(FormattedText.of("Подсказки для этой клетки пока нет."), iw)) rows.add(new Line(l, NightShell.MUTED, 10));
            }
        }
        int total = 0;
        for (var r : rows) total += r.height();
        howContent = total;
        int view = bottom - top;
        howScroll = Math.clamp(howScroll, 0, Math.max(0, total - view));
        g.enableScissor(x, top, x + w, bottom);
        int y = top - howScroll;
        for (var r : rows) {
            if (r.text() != null && y + 10 > top && y < bottom) g.text(font, r.text(), x + 1, y, r.color(), false);
            y += r.height();
        }
        g.disableScissor();
        NightMatchPages.scrollbar(g, x + w - 3, top, bottom, howScroll, total);
    }

    private static void openGuide(NightSections.Host host, Tile t) {
        if (NightSections.page(NightSections.GUIDE) == null) return;
        NightSections.focusItem(t.itemId().isEmpty() ? t.id() : t.itemId());
        host.open(NightSections.GUIDE);
    }

    // ---- input ----

    @Override
    public boolean click(NightSections.Host host, double mx, double my, int button) {
        if (button != InputConstants.MOUSE_BUTTON_LEFT) return false;
        return hits.click(mx, my);
    }

    @Override
    public boolean scroll(NightSections.Host host, double mx, double my, double amount) {
        if (mx >= NightKit.SPLIT && my >= HOW_TOP - 14 && my < HOW_BOTTOM) {
            howScroll = Math.max(0, howScroll - (int) Math.signum(amount) * 12);
            return true;
        }
        return false;
    }

    @Override
    public boolean key(NightSections.Host host, KeyEvent e) {
        Snapshot s = NightMatchPages.matchSnapshot();
        if (s == null) return false;
        Team team = view(s).team();
        if (team == null || team.tiles().isEmpty()) return false;
        int size = Math.max(1, team.size());
        int count = Math.min(team.tiles().size(), size * size);
        int cur = sel < 0 || sel >= count ? 0 : sel;
        int col = cur % size, row = cur / size;
        switch (e.key()) {
            case InputConstants.KEY_LEFT -> col = Math.max(0, col - 1);
            case InputConstants.KEY_RIGHT -> col = Math.min(size - 1, col + 1);
            case InputConstants.KEY_UP -> row = Math.max(0, row - 1);
            case InputConstants.KEY_DOWN -> row = Math.min(size - 1, row + 1);
            case InputConstants.KEY_R -> {
                Tile t = team.tiles().get(cur);
                if (t.hidden()) return false;
                if (NightSections.page(NightSections.GUIDE) != null) { openGuide(host, t); return true; }
                return BingoClassify.showsHint(t) && BingoBridge.openRecipe(t.itemHandle());
            }
            default -> { return false; }
        }
        int next = Math.min(count - 1, row * size + col);
        if (next != sel) { sel = next; howScroll = 0; }
        return true;
    }
}
