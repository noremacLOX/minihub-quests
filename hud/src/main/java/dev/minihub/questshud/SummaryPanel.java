package dev.minihub.questshud;

import com.mojang.blaze3d.platform.InputConstants;
import dev.minihub.questwire.ItogiData;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/** Сводка: header facts of the match, key moments computed from the data and a button that saves a summary picture. */
public final class SummaryPanel implements ItogiPanel {
    private ItogiData.Match cached;
    private SummaryCore.Result result;
    private final List<int[]> hits = new ArrayList<>(); // x, y, w, h, t
    private int[] saveBtn;
    private String message = "";
    private long messageUntil;

    @Override public String icon() { return "medal"; }
    @Override public String title() { return "Сводка"; }
    @Override public void reset(ItogiView view) { cached = null; result = null; message = ""; }

    @Override
    public void extract(GuiGraphicsExtractor g, ItogiView view, int x, int y, int w, int h, int mx, int my, float tick) {
        var c = new NominationMcCanvas(g, view);
        var m = view.match();
        if (m == null) { c.text("Загрузка…", x + 10, y + 10, c.muted()); return; }
        if (m != cached) { cached = m; result = SummaryCore.compute(m, c::itemName); }
        hits.clear();
        int pad = 8;
        int bx = x + pad, bw = w - pad * 2;
        // header block
        int headH = 74;
        c.frame(bx, y + pad, bw, headH, c.card(), c.line());
        c.text("Сводка матча", bx + 6, y + pad + 5, c.accent());
        String saveLabel = "Сохранить картинку";
        int sw = c.width(saveLabel) + 14;
        saveBtn = new int[]{bx + bw - 6 - sw, y + pad + 3, sw, 14};
        view.button(g, saveBtn[0], saveBtn[1], sw, 14, saveLabel, false, mx, my);
        if (System.nanoTime() < messageUntil && !message.isEmpty()) {
            int room = saveBtn[0] - 8 - (bx + 6 + c.width("Сводка матча") + 8);
            String msg = c.fit(message, room);
            c.text(msg, saveBtn[0] - 6 - c.width(msg), y + pad + 6, c.accent());
        }
        int colW = (bw - 12) / 4;
        var facts = result.facts();
        for (int i = 0; i < facts.size(); i++) {
            int fx = bx + 6 + (i % 4) * colW, fy = y + pad + 20 + (i / 4) * 25;
            c.text(facts.get(i).label(), fx, fy, c.muted());
            String value = facts.get(i).value();
            int room = colW - 6;
            int ink = i == 4 ? result.winnerColor() | 0xFF000000 : c.ink();
            // the "how" fact may be long: it uses the full width of the cells to its right is not needed, a tooltip shows the rest
            String shown = c.fit(value, room);
            c.text(shown, fx, fy + 10, ink);
            if (!shown.equals(value) && mx >= fx && mx < fx + room && my >= fy && my < fy + 20) view.tooltip(value);
        }
        // key moments
        int top = y + pad + headH + 8;
        c.text("Ключевые моменты", bx, top, c.accent());
        top += 13;
        var moments = result.moments();
        if (moments.isEmpty()) c.text("В этом матче пока нечего выделить", bx, top + 2, c.muted());
        int gap = 6, cw = (bw - gap) / 2, ch = 34;
        for (int i = 0; i < moments.size(); i++) {
            var mo = moments.get(i);
            int cx = bx + (i % 2) * (cw + gap), cy = top + (i / 2) * (ch + gap);
            if (cy + ch > y + h) break;
            boolean over = mx >= cx && my >= cy && mx < cx + cw && my < cy + ch;
            c.frame(cx, cy, cw, ch, over ? c.paper() : c.card(), c.line());
            c.fill(cx + 1, cy + 1, cx + 4, cy + ch - 1, (mo.color() == 0 ? 0x9AA0AA : mo.color()) | 0xFF000000);
            String clock = NominationsCore.clock(mo.t());
            c.text(clock, cx + cw - 5 - c.width(clock), cy + 4, c.muted());
            c.text(c.fit(mo.title(), cw - 14 - c.width(clock)), cx + 8, cy + 4, c.accent());
            String text = c.fit(mo.text(), cw - 14);
            c.text(text, cx + 8, cy + 19, c.ink());
            if (over) view.tooltip(text.equals(mo.text()) ? "Показать на карте" : mo.text());
            hits.add(new int[]{cx, cy, cw, ch, mo.t()});
        }
    }

    @Override
    public boolean click(ItogiView view, double mx, double my, int button) {
        if (button != InputConstants.MOUSE_BUTTON_LEFT || result == null) return false;
        if (saveBtn != null && mx >= saveBtn[0] && my >= saveBtn[1] && mx < saveBtn[0] + saveBtn[2] && my < saveBtn[1] + saveBtn[3]) {
            var m = view.match();
            var mc = Minecraft.getInstance();
            message = m == null || mc == null ? "Итоги ещё не загружены" : ItogiExport.save(mc, m, result);
            messageUntil = System.nanoTime() + 4_000_000_000L;
            return true;
        }
        for (var hit : hits) {
            if (mx >= hit[0] && my >= hit[1] && mx < hit[0] + hit[2] && my < hit[1] + hit[3]) {
                view.openMapAt(hit[4]);
                return true;
            }
        }
        return false;
    }
}
