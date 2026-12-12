package dev.minihub.questshud;

import com.mojang.blaze3d.platform.InputConstants;
import dev.minihub.questshud.BingoData.Feed;
import dev.minihub.questshud.BingoData.Snapshot;
import dev.minihub.questshud.BingoData.Team;
import dev.minihub.questshud.NightMatchPages.Kpi;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.world.item.ItemStack;

/** "Лента" (prototype V.feed): event counters, filter chips and the match feed newest first; the full line on the right. */
final class NightFeedPage implements NightSections.Page {
    private static final String[] FILTERS = {"Все", "Моя команда"};
    private static final int TOP = 102, ROW = 14;

    private final NightKit.Hits hits = new NightKit.Hits();
    private final NightKit.Scroll scroll = new NightKit.Scroll();
    private int filter;
    /** Selected line (records compare by value, so it survives snapshot rebuilds); null = none. */
    private Feed selected;

    @Override public String title() { return "Лента"; }
    @Override public String icon() { return BingoTabs.ICON_FEED; }

    @Override public boolean available(NightSections.Host host) { return NightMatchPages.matchSnapshot() != null; }

    @Override public void reset(NightSections.Host host) { scroll.offset = 0; selected = null; }

    @Override public String hint(NightSections.Host host) { return "Новые события сверху"; }

    private List<Feed> filtered(Snapshot s) {
        List<Feed> out = new ArrayList<>();
        for (int i = s.feed().size() - 1; i >= 0; i--) {
            Feed f = s.feed().get(i);
            if (filter == 1 && (s.myTeam() == null || !f.teamKey().equals(s.myTeam()))) continue;
            out.add(f);
        }
        return out;
    }

    /** Line text without Bingo's "[m:ss]" prefix and without the leading team name (drawn in its own column). */
    static String text(Feed f, Team team) {
        String raw = BingoDraw.feedText(BingoDraw.plain(f.text()));
        if (team != null) {
            String name = NightMatchPages.teamName(team);
            if (!name.isEmpty() && raw.startsWith(name)) raw = raw.substring(name.length()).stripLeading();
        }
        return raw;
    }

    @Override
    public void extract(GuiGraphicsExtractor g, NightSections.Host host, int mx, int my, float tick) {
        hits.clear();
        var font = host.font();
        Snapshot s = NightMatchPages.matchSnapshot();
        List<Feed> all = s == null ? List.of() : s.feed();
        Team mine = s == null ? null : s.mine();
        if (s != null && s.team(s.myTeam()) == null) mine = null;
        List<Kpi> kpis = new ArrayList<>();
        kpis.add(new Kpi("Событий", String.valueOf(all.size()), 0));
        kpis.add(new Kpi("Последнее", all.isEmpty() ? "пока нет" : NightKit.clock(all.get(all.size() - 1).seconds()),
            all.isEmpty() ? NightShell.MUTED : 0));
        if (mine == null) kpis.add(new Kpi("Твоя команда", "нет команды", NightShell.MUTED));
        else {
            int own = 0;
            for (Feed f : all) if (f.teamKey().equals(mine.key())) own++;
            kpis.add(new Kpi("Твоя команда", own + " " + NightKit.plural(own, "событие", "события", "событий"),
                NightMatchPages.color(mine), NightMatchPages.color(mine)));
        }
        NightMatchPages.strip(g, font, kpis);
        NightKit.split(g);
        if (s == null) {
            NightKit.empty(g, font, "Лента появится, когда начнётся матч", NightKit.CX, NightKit.BODY_Y, NightKit.CR - NightKit.CX, NightKit.BOTTOM - NightKit.BODY_Y);
            return;
        }
        int x = NightKit.CX;
        for (int i = 0; i < FILTERS.length; i++) {
            int w = NightKit.chipWidth(font, FILTERS[i]);
            boolean over = NightMatchPages.inside(mx, my, x, 84, w, 13);
            NightKit.chip(g, font, x, 84, FILTERS[i], filter == i, over);
            int index = i;
            hits.add(x, 84, w, 13, () -> { filter = index; scroll.offset = 0; });
            x += w + 4;
        }
        List<Feed> list = filtered(s);
        int content = list.size() * ROW;
        int view = NightKit.BOTTOM - TOP;
        scroll.clamp(content, view);
        // time column as wide as the widest time in the list ("h:mm:ss" from one hour), at least "00:00"
        int timeW = font.width("00:00");
        for (Feed f : list) timeW = Math.max(timeW, font.width(NightKit.clock(f.seconds())));
        int dotX = 9 + timeW + 4, nameX = dotX + 10;
        Feed hover = null;
        if (list.isEmpty()) {
            NightKit.empty(g, font, filter == 1 && mine == null ? "Ты не в команде" : "Пока ничего не произошло",
                NightKit.CX, TOP, NightKit.CR - NightKit.CX, view);
        }
        g.enableScissor(0, TOP - 1, NightKit.SPLIT, NightKit.BOTTOM);
        for (int i = 0; i < list.size(); i++) {
            int y = TOP + i * ROW - scroll.offset;
            if (y + ROW <= TOP || y >= NightKit.BOTTOM) continue;
            Feed f = list.get(i);
            Team t = s.team(f.teamKey());
            boolean over = my >= TOP && my < NightKit.BOTTOM && NightMatchPages.inside(mx, my, 5, y, 341, ROW - 1);
            if (over) hover = f;
            NightKit.row(g, 5, y, 341, ROW - 1, f.equals(selected), over);
            int ty = y + 3;
            g.text(font, NightKit.clock(f.seconds()), 9, ty, NightKit.DIM, false);
            int tx = dotX;
            if (t != null) {
                NightKit.dot(g, dotX, ty, 7, NightMatchPages.color(t));
                String name = NightMatchPages.fit(font, NightMatchPages.teamName(t), 80);
                g.text(font, name, nameX, ty, NightMatchPages.color(t), false);
                tx = nameX + font.width(name) + 4;
            }
            ItemStack stack = EngineSnapshot.stack(f.itemId());
            if (stack != null) {
                g.pose().pushMatrix();
                g.pose().translate(tx, y + 2).scale(10 / 16f);
                g.fakeItem(stack, 0, 0);
                g.pose().popMatrix();
                tx += 13;
            }
            NightKit.cut(g, font, text(f, t), tx, ty, NightKit.CR - tx, t == null ? NightShell.INK : NightShell.MUTED);
            Feed line = f;
            hits.add(5, Math.max(y, TOP), 341, Math.min(y + ROW - 1, NightKit.BOTTOM) - Math.max(y, TOP),
                () -> selected = line.equals(selected) ? null : line);
        }
        g.disableScissor();
        NightMatchPages.scrollbar(g, NightKit.CR + 4, TOP, NightKit.BOTTOM, scroll.offset, content);
        detail(g, font, s, hover != null ? hover : selected != null && s.feed().contains(selected) ? selected : null);
    }

    private static void detail(GuiGraphicsExtractor g, Font font, Snapshot s, Feed f) {
        int x = NightKit.DX, w = NightKit.DR - NightKit.DX;
        NightKit.title(g, font, "Лента", x, 86, w, NightShell.INK);
        int y = NightKit.wrap(g, font, "Что происходит прямо сейчас. Новые события сверху.", x, 100, w, NightShell.MUTED, 3);
        if (f == null) return;
        y += 10;
        NightShell.heading(g, font, "Событие", x, y, NightShell.MUTED);
        y += 13;
        Team t = s.team(f.teamKey());
        String time = NightKit.clock(f.seconds());
        g.text(font, time, x, y, NightKit.DIM, false);
        if (t != null) {
            int tx = x + Math.max(font.width("00:00"), font.width(time)) + 6;
            NightKit.dot(g, tx, y, 7, NightMatchPages.color(t));
            NightKit.cut(g, font, NightMatchPages.teamName(t), tx + 11, y, x + w - tx - 11, NightMatchPages.color(t));
        }
        y += 13;
        ItemStack stack = EngineSnapshot.stack(f.itemId());
        if (stack != null) {
            g.fakeItem(stack, x, y - 2);
            NightKit.title(g, font, stack.getHoverName().getString(), x + 20, y + 2, w - 20, NightShell.INK);
            y += 20;
        }
        NightKit.wrap(g, font, text(f, t), x, y, w, NightShell.INK, Math.max(1, (NightKit.BOTTOM - 4 - y) / 10));
    }

    @Override
    public boolean click(NightSections.Host host, double mx, double my, int button) {
        return button == InputConstants.MOUSE_BUTTON_LEFT && hits.click(mx, my);
    }

    @Override
    public boolean scroll(NightSections.Host host, double mx, double my, double amount) {
        Snapshot s = NightMatchPages.matchSnapshot();
        if (s == null || mx >= NightKit.SPLIT) return false;
        return scroll.wheel(amount, ROW * 2, filtered(s).size() * ROW, NightKit.BOTTOM - TOP);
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
        var list = filtered(s);
        if (list.isEmpty()) return false;
        int index = selected == null ? -1 : list.indexOf(selected);
        index = Math.clamp(index < 0 ? (dir > 0 ? 0 : list.size() - 1) : index + dir, 0, list.size() - 1);
        selected = list.get(index);
        int y = index * ROW;
        int view = NightKit.BOTTOM - TOP;
        if (y < scroll.offset) scroll.offset = y;
        else if (y + ROW > scroll.offset + view) scroll.offset = y + ROW - view;
        return true;
    }
}
