package dev.minihub.questshud;

import com.mojang.blaze3d.platform.InputConstants;
import dev.minihub.questshud.BingoData.Snapshot;
import dev.minihub.questshud.BingoData.Team;
import java.util.List;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/**
 * Mini cards of several teams side by side, scaled so they never leave the panel (wraps to more rows when needed).
 * Used by "Команды" (live cards, click opens the big card) and "Карточки" (final cards of the finished game).
 */
class BingoTeamsPanel implements BingoPanel {
    private final BingoDraw.Hits hits = new BingoDraw.Hits();
    private final boolean finalCards;

    BingoTeamsPanel() { this(false); }

    BingoTeamsPanel(boolean finalCards) { this.finalCards = finalCards; }

    @Override public String icon() { return finalCards ? BingoTabs.ICON_CARD : BingoTabs.ICON_TEAMS; }
    @Override public String title() { return finalCards ? "Карточки" : "Команды"; }

    private List<Team> source(Snapshot s) {
        if (finalCards && s.over() != null && !s.over().cards().isEmpty()) return s.over().cards();
        return s.teams();
    }

    @Override
    public void extract(GuiGraphicsExtractor g, ItogiView view, int x, int y, int w, int h, int mx, int my, float tick) {
        Snapshot s = BingoBridge.snapshot();
        hits.clear();
        if (s == null) { BingoPanel.unavailable(g, view, x, y, w, h); return; }
        var teams = source(s);
        var font = view.font();
        if (teams.isEmpty()) {
            String t = "Карточек пока нет";
            g.text(font, t, x + (w - font.width(t)) / 2, y + h / 2 - 4, view.muted(), false);
            return;
        }
        if (!finalCards) { row(g, view, s, teams, x, y, w, h, mx, my); return; }
        int pad = 6;
        int ax = x + pad, ay = y + pad, aw = w - pad * 2, ah = h - pad * 2;
        int n = teams.get(0).size();
        int header = 12;
        int footer = finalCards ? 12 : 24;
        var layout = BingoDraw.fit(teams.size(), aw, ah, n, header, footer, 8);
        int blockH = layout.rows() * (header + layout.cell() * n + 6 + footer) + (layout.rows() - 1) * 8;
        int top = ay + Math.max(0, (ah - blockH) / 2);
        g.enableScissor(x, y, x + w, y + h);
        BingoDraw.Hit hover = null;
        Team hoverOwner = null;
        for (int i = 0; i < teams.size(); i++) {
            Team t = teams.get(i);
            int row = i / layout.perRow();
            int col = i % layout.perRow();
            int inRow = Math.min(layout.perRow(), teams.size() - row * layout.perRow());
            int rowW = inRow * layout.slotW() + (inRow - 1) * 8;
            int sx = ax + (aw - rowW) / 2 + col * (layout.slotW() + 8);
            int sy = top + row * (header + layout.cell() * n + 6 + footer + 8);
            int gridW = layout.cell() * n;
            int gx = sx + (layout.slotW() - gridW) / 2;
            // header: team name in its colour
            boolean mine = t.key().equals(s.myTeam());
            boolean winner = finalCards && s.over() != null && t.key().equals(s.over().winner());
            String name = t.plainName() + (mine && !finalCards ? " · ты" : "") + (winner ? " · ПОБЕДИТЕЛЬ!" : "");
            name = BingoDraw.fit(font, name, layout.slotW());
            g.text(font, name, sx + (layout.slotW() - font.width(name)) / 2, sy, BingoDraw.opaque(t.color()), false);
            int gy = sy + header;
            g.fill(gx - 3, gy - 3, gx + gridW + 3, gy + gridW + 3, view.line());
            g.fill(gx - 2, gy - 2, gx + gridW + 2, gy + gridW + 2, view.paper());
            var hit = BingoDraw.grid(g, view, s, t, gx, gy, layout.cell(), mx, my);
            if (hit != null) { hover = hit; hoverOwner = t; }
            // footer
            int fy = gy + gridW + 5;
            String score = "Предметов " + t.items() + " · линий " + t.lines();
            if (font.width(score) > layout.slotW()) score = t.items() + " пр. · " + t.lines() + " лин.";
            g.text(font, BingoDraw.fit(font, score, layout.slotW()), sx + (layout.slotW() - font.width(BingoDraw.fit(font, score, layout.slotW()))) / 2, fy, view.ink(), false);
            if (!finalCards) {
                String players = BingoDraw.fit(font, String.join(", ", t.playerNames()), layout.slotW());
                g.text(font, players, sx + (layout.slotW() - font.width(players)) / 2, fy + 11, view.muted(), false);
            }
        }
        g.disableScissor();
        if (hover != null) BingoDraw.tip(g, view, BingoDraw.tooltip(s, hoverOwner, hover.tile(), false), mx, my);
    }

    // ---- "Команды": one row, two big cards at a time, horizontal scroll by whole cards ----

    private double scrollPos;       // in cards (smoothly follows target)
    private double target;          // snapped to a whole card
    private long lastFrame;
    private boolean dragging;
    private int dragGrab;
    private int trackX, trackY, trackW;
    private int maxScroll;

    @Override public void reset(ItogiView view) { scrollPos = target = 0; dragging = false; }

    private List<Team> ordered(Snapshot s, List<Team> teams) {
        var list = new java.util.ArrayList<Team>(teams);
        list.sort((a, b) -> Boolean.compare(!a.key().equals(s.myTeam()), !b.key().equals(s.myTeam()))); // own team first (stable for the rest)
        return list;
    }

    private void row(GuiGraphicsExtractor g, ItogiView view, Snapshot s, List<Team> source, int x, int y, int w, int h, int mx, int my) {
        var font = view.font();
        var teams = ordered(s, source);
        int count = teams.size();
        maxScroll = Math.max(0, count - 2);
        boolean bar = count > 2;
        int gap = 8;
        int barH = bar ? 14 : 0;
        int slotW = (w - 3 * gap) / 2;
        int n = teams.get(0).size();
        int header = 12, footer = 24;
        int cell = Math.clamp(Math.min((slotW - 8) / n, (h - header - footer - barH - 14) / n), 8, 44);
        int gridW = cell * n;
        // smooth follow of the target
        long now = System.nanoTime();
        double dt = lastFrame == 0 ? 0 : Math.min(.1, (now - lastFrame) / 1e9);
        lastFrame = now;
        if (!dragging) {
            double k = 1 - Math.exp(-dt * 14);
            scrollPos += (target - scrollPos) * k;
            if (Math.abs(target - scrollPos) < .004) scrollPos = target;
        }
        scrollPos = Math.clamp(scrollPos, 0, maxScroll);
        int shown = Math.min(2, count);
        int rowW = shown * slotW + (shown - 1) * gap;
        int startX = bar ? x + gap : x + (w - rowW) / 2;
        int top = y + Math.max(2, (h - barH - (header + gridW + 6 + footer)) / 2);
        g.enableScissor(x, y, x + w, y + h - barH);
        BingoDraw.Hit hover = null;
        Team hoverOwner = null;
        for (int i = 0; i < count; i++) {
            int sx = startX + (int) Math.round((i - scrollPos) * (slotW + gap));
            if (sx + slotW < x || sx > x + w) continue;
            Team t = teams.get(i);
            int gx = sx + (slotW - gridW) / 2;
            boolean mine = t.key().equals(s.myTeam());
            String name = BingoDraw.fit(font, t.plainName() + (mine ? " · ты" : ""), slotW);
            g.text(font, name, sx + (slotW - font.width(name)) / 2, top, BingoDraw.opaque(t.color()), false);
            int gy = top + header;
            g.fill(gx - 3, gy - 3, gx + gridW + 3, gy + gridW + 3, view.line());
            g.fill(gx - 2, gy - 2, gx + gridW + 2, gy + gridW + 2, view.paper());
            var hit = BingoDraw.grid(g, view, s, t, gx, gy, cell, mx, my);
            if (hit != null && my < y + h - barH && !dragging) { hover = hit; hoverOwner = t; }
            int fy = gy + gridW + 5;
            String score = BingoDraw.fit(font, "Предметов " + t.items() + " · линий " + t.lines(), slotW);
            g.text(font, score, sx + (slotW - font.width(score)) / 2, fy, view.ink(), false);
            String players = BingoDraw.fit(font, String.join(", ", t.playerNames()), slotW);
            g.text(font, players, sx + (slotW - font.width(players)) / 2, fy + 11, view.muted(), false);
        }
        g.disableScissor();
        if (hover != null) BingoDraw.tip(g, view, BingoDraw.tooltip(s, hoverOwner, hover.tile(), false), mx, my);
        if (bar) drawBar(g, view, x, y + h - barH, w, mx, my, count);
        else { dragging = false; }
    }

    private void drawBar(GuiGraphicsExtractor g, ItogiView view, int x, int y, int w, int mx, int my, int count) {
        int a = 12;
        view.button(g, x + 4, y + 1, a, 11, "◀", false, mx, my);
        view.button(g, x + w - 4 - a, y + 1, a, 11, "▶", false, mx, my);
        hits.add(x + 4, y + 1, a, 11, () -> slideTo(target - 1));
        hits.add(x + w - 4 - a, y + 1, a, 11, () -> slideTo(target + 1));
        trackX = x + 4 + a + 3;
        trackW = w - 8 - 2 * a - 6;
        trackY = y + 3;
        g.fill(trackX, trackY, trackX + trackW, trackY + 7, view.card());
        BingoDraw.border(g, trackX, trackY, trackW, 7, 1, view.line());
        int thumbW = Math.max(16, trackW * 2 / count);
        int thumbX = trackX + (int) Math.round((trackW - thumbW) * (maxScroll == 0 ? 0 : scrollPos / maxScroll));
        g.fill(thumbX, trackY + 1, thumbX + thumbW, trackY + 6, dragging ? view.accent() : view.line());
    }

    private void slideTo(double cards) { target = Math.clamp(Math.round(cards), 0, maxScroll); }

    @Override
    public boolean drag(ItogiView view, double mx, double my, double dx, double dy) {
        if (!dragging || maxScroll == 0) return false;
        int thumbW = Math.max(16, trackW * 2 / (maxScroll + 2));
        double frac = (mx - trackX - dragGrab) / Math.max(1, trackW - thumbW);
        scrollPos = Math.clamp(frac * maxScroll, 0, maxScroll);
        target = scrollPos;
        return true;
    }

    @Override
    public boolean release(ItogiView view, double mx, double my) {
        if (!dragging) return false;
        dragging = false;
        slideTo(scrollPos); // snap to the nearest whole card
        return true;
    }

    @Override
    public boolean scroll(ItogiView view, double mx, double my, double amount) {
        if (finalCards || maxScroll == 0) return false;
        slideTo(target - Math.signum(amount));
        return true;
    }

    @Override
    public boolean key(ItogiView view, net.minecraft.client.input.KeyEvent event) {
        if (finalCards || maxScroll == 0) return false;
        if (event.key() == InputConstants.KEY_LEFT) { slideTo(target - 1); return true; }
        if (event.key() == InputConstants.KEY_RIGHT) { slideTo(target + 1); return true; }
        return false;
    }

    @Override
    public boolean click(ItogiView view, double mx, double my, int button) {
        if (button != InputConstants.MOUSE_BUTTON_LEFT) return false;
        if (!finalCards && maxScroll > 0 && my >= trackY - 1 && my < trackY + 8 && mx >= trackX && mx < trackX + trackW) {
            int thumbW = Math.max(16, trackW * 2 / (maxScroll + 2));
            int thumbX = trackX + (int) Math.round((trackW - thumbW) * (scrollPos / maxScroll));
            if (mx >= thumbX && mx < thumbX + thumbW) { dragging = true; dragGrab = (int) (mx - thumbX); }
            else slideTo(target + (mx < thumbX ? -1 : 1));
            return true;
        }
        return hits.click(mx, my);
    }
}
