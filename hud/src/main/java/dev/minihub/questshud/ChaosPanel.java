package dev.minihub.questshud;

import net.minecraft.client.gui.GuiGraphicsExtractor;

/** Reveal of who sabotaged whom (idea 13). Layout lives in ChaosDraw. */
public final class ChaosPanel implements ItogiPanel {
    private final ChaosDraw draw = new ChaosDraw();
    private int px, py, pw, ph;

    @Override public String icon() { return "😈"; }
    @Override public String title() { return "Переполох"; }
    @Override public void reset(ItogiView view) { draw.reset(); }
    @Override public void extract(GuiGraphicsExtractor g, ItogiView view, int x, int y, int w, int h, int mouseX, int mouseY, float tick) {
        px = x; py = y; pw = w; ph = h;
        var c = new NominationMcCanvas(g, view);
        draw.draw(c, view.match(), view.teamMode(), x, y, w, h);
        String tip = draw.hover(x + 8, w - 16, mouseX, mouseY);
        if (tip != null) view.tooltip(tip);
    }
    @Override public boolean scroll(ItogiView view, double mouseX, double mouseY, double amount) {
        return draw.scroll(mouseX, mouseY, amount, px, py, pw, ph);
    }
}
