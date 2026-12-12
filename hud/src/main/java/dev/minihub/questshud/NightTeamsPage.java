package dev.minihub.questshud;

import com.mojang.blaze3d.platform.InputConstants;
import dev.minihub.questshud.BingoData.Snapshot;
import dev.minihub.questshud.BingoData.Team;
import dev.minihub.questshud.NightMatchPages.Kpi;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.KeyEvent;

/** "Команды" (prototype V.teams): leader KPIs, the team table with progress bars and the players of the selected team. */
final class NightTeamsPage implements NightSections.Page {
    private static final int[] COLS = {9, 24, 110, 238, 282};
    private static final String[] HEADS = {"#", "Команда", "Игроки", "Клетки", ""};
    private static final int TOP = 98, ROW = 20;

    private final NightKit.Hits hits = new NightKit.Hits();
    private final NightKit.Scroll scroll = new NightKit.Scroll();
    /** Selected team key; null = the own team (or the leader). */
    private String selected;

    @Override public String title() { return "Команды"; }
    @Override public String icon() { return BingoTabs.ICON_TEAMS; }

    @Override public boolean available(NightSections.Host host) { return NightMatchPages.matchSnapshot() != null; }

    @Override public void reset(NightSections.Host host) { selected = null; scroll.offset = 0; }

    @Override public String hint(NightSections.Host host) { return "Клик по команде · подробности справа"; }

    private Team selectedTeam(Snapshot s, List<Team> ranked) {
        Team t = selected == null ? null : s.team(selected);
        if (t == null) t = s.mine();
        if (t == null && !ranked.isEmpty()) t = ranked.get(0);
        return t;
    }

    @Override
    public void extract(GuiGraphicsExtractor g, NightSections.Host host, int mx, int my, float tick) {
        hits.clear();
        var font = host.font();
        Snapshot s = NightMatchPages.matchSnapshot();
        List<Team> ranked = s == null ? List.of() : NightMatchPages.ranked(s);
        List<Kpi> kpis = new ArrayList<>();
        for (int i = 0; i < Math.min(4, ranked.size()); i++) {
            Team t = ranked.get(i);
            kpis.add(new Kpi(NightMatchPages.teamName(t), t.items() + " кл. · " + t.lines() + " лин.", 0, NightMatchPages.color(t)));
        }
        NightMatchPages.strip(g, font, kpis);
        NightKit.split(g);
        if (ranked.isEmpty()) {
            NightKit.empty(g, font, "Команды появятся, когда начнётся матч", NightKit.CX, NightKit.BODY_Y, NightKit.CR - NightKit.CX, NightKit.BOTTOM - NightKit.BODY_Y);
            return;
        }
        Team sel = selectedTeam(s, ranked);
        Team mine = s.mine();
        NightKit.tableHead(g, font, 84, COLS, HEADS);
        int content = ranked.size() * ROW;
        int view = NightKit.BOTTOM - TOP;
        scroll.clamp(content, view);
        g.enableScissor(0, TOP - 1, NightKit.SPLIT, NightKit.BOTTOM);
        for (int i = 0; i < ranked.size(); i++) {
            Team t = ranked.get(i);
            int y = TOP + i * ROW - scroll.offset;
            if (y + ROW <= TOP || y >= NightKit.BOTTOM) continue;
            boolean over = my >= TOP && my < NightKit.BOTTOM && NightMatchPages.inside(mx, my, 5, y, 341, ROW - 1);
            boolean on = sel != null && t.key().equals(sel.key());
            NightKit.row(g, 5, y, 341, ROW - 1, on, over);
            int ty = y + (ROW - 9) / 2;
            g.text(font, String.valueOf(i + 1), COLS[0], ty, NightShell.MUTED, false);
            NightKit.dot(g, COLS[1], ty + 1, 7, NightMatchPages.color(t));
            boolean me = mine != null && t.key().equals(mine.key());
            NightKit.cut(g, font, NightMatchPages.teamName(t), COLS[1] + 11, ty, COLS[2] - COLS[1] - 15, NightMatchPages.color(t));
            String players = t.playerNames().isEmpty() ? "нет игроков" : String.join(", ", t.playerNames());
            NightKit.cut(g, font, players, COLS[2], ty, COLS[3] - COLS[2] - 6, me ? NightShell.INK : NightShell.MUTED);
            g.text(font, String.valueOf(t.items()), COLS[3], ty, NightShell.INK, false);
            int total = Math.max(1, Math.min(t.tiles().size(), t.size() * t.size()));
            NightKit.bar(g, COLS[4], y + 7, NightKit.CR - COLS[4], 6, t.items() / (double) total, NightMatchPages.color(t));
            String key = t.key();
            hits.add(5, Math.max(y, TOP), 341, Math.min(y + ROW - 1, NightKit.BOTTOM) - Math.max(y, TOP), () -> selected = key);
        }
        g.disableScissor();
        NightMatchPages.scrollbar(g, NightKit.CR + 4, TOP, NightKit.BOTTOM, scroll.offset, content);
        if (sel != null) detail(g, host, font, sel, mine, mx, my);
    }

    private void detail(GuiGraphicsExtractor g, NightSections.Host host, Font font, Team t, Team mine, int mx, int my) {
        int x = NightKit.DX, w = NightKit.DR - NightKit.DX;
        NightKit.dot(g, x, 87, 7, NightMatchPages.color(t));
        NightKit.title(g, font, NightMatchPages.teamName(t), x + 11, 86, w - 11, NightShell.INK);
        int need = NightMatchPages.lineNeed(t, NightMatchPages.lockout());
        String needText = need == NightMatchPages.NO_LINE ? "линий не собрать" : need == 0 ? "линия есть" : "до линии " + need;
        int y = NightKit.wrap(g, font, "Клеток " + t.items() + " · линий " + t.lines() + " · " + needText, x, 100, w, NightShell.MUTED, 2);
        if (mine != null && t.key().equals(mine.key())) {
            g.text(font, "Твоя команда", x, y + 1, NightShell.MINT, false);
            y += 11;
        }
        int head = Math.max(124, y + 6);
        NightShell.heading(g, font, "Игроки", x, head, NightShell.MUTED);
        int py = head + 13;
        int limit = 286;
        var names = t.playerNames();
        var ids = t.playerIds();
        if (names.isEmpty()) g.text(font, "Пока никого", x, py, NightShell.MUTED, false);
        for (int i = 0; i < names.size(); i++) {
            if (py + 14 > limit && i < names.size() - 1) {
                g.text(font, "и ещё " + (names.size() - i), x, py + 1, NightShell.MUTED, false);
                break;
            }
            if (i < ids.size() && ids.get(i) != null) NightKit.head(g, host, ids.get(i), x + 1, py, 10);
            else NightKit.dot(g, x, py, 10, NightMatchPages.color(t));
            NightKit.cut(g, font, names.get(i), x + 14, py + 1, w - 14, NightShell.INK);
            py += 14;
        }
        boolean over = NightMatchPages.inside(mx, my, x, 296, w, 20);
        NightShell.button(g, font, x, 296, w, 20, "Открыть карточку", NightShell.Style.PRIMARY, true, over);
        if (over) NightMatchPages.hand(g);
        String key = t.key();
        hits.add(x, 296, w, 20, () -> {
            NightSections.focusTeam(key);
            host.open(NightSections.CARD);
        });
    }

    @Override
    public boolean click(NightSections.Host host, double mx, double my, int button) {
        return button == InputConstants.MOUSE_BUTTON_LEFT && hits.click(mx, my);
    }

    @Override
    public boolean scroll(NightSections.Host host, double mx, double my, double amount) {
        Snapshot s = NightMatchPages.matchSnapshot();
        if (s == null || mx >= NightKit.SPLIT) return false;
        return scroll.wheel(amount, ROW, s.teams().size() * ROW, NightKit.BOTTOM - TOP);
    }

    @Override
    public boolean key(NightSections.Host host, KeyEvent e) {
        int dir = switch (e.key()) {
            case InputConstants.KEY_UP -> -1;
            case InputConstants.KEY_DOWN -> 1;
            default -> 0;
        };
        if (dir == 0) return false;
        Snapshot s = NightMatchPages.matchSnapshot();
        if (s == null) return false;
        var ranked = NightMatchPages.ranked(s);
        if (ranked.isEmpty()) return false;
        Team cur = selectedTeam(s, ranked);
        int index = cur == null ? 0 : Math.max(0, ranked.indexOf(cur));
        index = Math.clamp(index + dir, 0, ranked.size() - 1);
        selected = ranked.get(index).key();
        int y = index * ROW;
        int view = NightKit.BOTTOM - TOP;
        if (y < scroll.offset) scroll.offset = y;
        else if (y + ROW > scroll.offset + view) scroll.offset = y + ROW - view;
        return true;
    }
}
