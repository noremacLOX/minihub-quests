package dev.minihub.questshud;

import com.mojang.blaze3d.platform.InputConstants;
import dev.minihub.questshud.BingoData.Feed;
import dev.minihub.questshud.BingoData.Snapshot;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/** "Лента": the full message history of the match, newest first, with the filter Все / Моя команда. */
final class BingoFeedPanel implements BingoPanel {
    private static final String[] FILTERS = {"Все", "Моя команда"};
    private final BingoDraw.Hits hits = new BingoDraw.Hits();
    private int filter;
    private int scroll;
    private String tip;

    @Override public String icon() { return BingoTabs.ICON_FEED; }
    @Override public String title() { return "Лента"; }

    @Override public void reset(ItogiView view) { scroll = 0; }

    private List<Feed> filtered(Snapshot s) {
        if (filter < 0 || filter >= FILTERS.length) filter = 0;
        List<Feed> out = new ArrayList<>();
        for (int i = s.feed().size() - 1; i >= 0; i--) {
            Feed f = s.feed().get(i);
            if (filter == 1 && !f.teamKey().equals(s.myTeam())) continue;
            out.add(f);
        }
        return out;
    }

    @Override
    public void extract(GuiGraphicsExtractor g, ItogiView view, int x, int y, int w, int h, int mx, int my, float tick) {
        Snapshot s = BingoBridge.snapshot();
        hits.clear();
        if (s == null) { BingoPanel.unavailable(g, view, x, y, w, h); return; }
        var font = view.font();
        int bx = x + 6;
        for (int i = 0; i < FILTERS.length; i++) {
            int bw = font.width(FILTERS[i]) + 12;
            view.button(g, bx, y + 5, bw, 14, FILTERS[i], filter == i, mx, my);
            int idx = i;
            hits.add(bx, y + 5, bw, 14, () -> { filter = idx; scroll = 0; });
            bx += bw + 2;
        }
        String clock = "";
        if (s.ingameSec() != BingoBridge.NONE) clock = "Время: " + BingoDraw.time(s.ingameSec());
        if (s.remainingSec() != BingoBridge.NONE && s.remainingSec() > 0) clock += " · Осталось: " + BingoDraw.time(s.remainingSec());
        g.text(font, clock, x + w - 6 - font.width(clock), y + 8, view.muted(), false);

        tip = null;
        var list = filtered(s);
        int top = y + 26;
        int rowH = 14;
        int visible = Math.max(1, (y + h - 4 - top) / rowH);
        scroll = Math.clamp(scroll, 0, Math.max(0, list.size() - visible));
        if (list.isEmpty()) {
            String empty = "Пока ничего не произошло";
            g.text(font, empty, x + 8, top + 4, view.muted(), false);
        }
        g.enableScissor(x, top, x + w, y + h - 2);
        for (int i = 0; i < visible && scroll + i < list.size(); i++) {
            Feed f = list.get(scroll + i);
            int ry = top + i * rowH;
            var t = s.team(f.teamKey());
            g.text(font, BingoDraw.time(f.seconds()), x + 8, ry + 3, view.muted(), false);
            int tx = x + 8 + font.width("00:00") + 6;
            if (t != null) g.fill(tx, ry + 4, tx + 5, ry + 10, BingoDraw.opaque(t.color()));
            if (BingoDraw.text(g, font, BingoDraw.body(f.text()), tx + 9, ry + 3, view.ink(), x + w - 12 - tx - 9) && mx >= x && mx < x + w && my >= ry && my < ry + rowH) {
                tip = BingoDraw.plain(f.text());
            }
            g.fill(x + 6, ry + rowH - 1, x + w - 6, ry + rowH, view.line());
        }
        g.disableScissor();
        if (tip != null) BingoDraw.tip(g, view, java.util.List.of(net.minecraft.network.chat.Component.literal(BingoDraw.feedText(tip))), mx, my);
        if (list.size() > visible) {
            int th = y + h - 4 - top;
            int bh = Math.max(10, th * visible / list.size());
            int by = top + (th - bh) * scroll / Math.max(1, list.size() - visible);
            g.fill(x + w - 5, top, x + w - 3, top + th, view.card());
            g.fill(x + w - 5, by, x + w - 3, by + bh, view.line());
        }
    }

    @Override
    public boolean click(ItogiView view, double mx, double my, int button) {
        return button == InputConstants.MOUSE_BUTTON_LEFT && hits.click(mx, my);
    }

    @Override
    public boolean scroll(ItogiView view, double mx, double my, double amount) {
        scroll -= (int) Math.signum(amount) * 2;
        scroll = Math.max(0, scroll);
        return true;
    }
}
