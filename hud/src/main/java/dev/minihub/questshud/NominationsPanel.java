package dev.minihub.questshud;

import net.minecraft.client.gui.GuiGraphicsExtractor;

/** Podium and joke nominations (idea 10). Layout lives in NominationsDraw, numbers in NominationsCore. */
public final class NominationsPanel implements ItogiPanel {
    @Override public String icon() { return "🏆"; }
    @Override public String title() { return "Номинации"; }
    @Override public void extract(GuiGraphicsExtractor g, ItogiView view, int x, int y, int w, int h, int mouseX, int mouseY, float tick) {
        var c = new NominationMcCanvas(g, view);
        var m = view.match();
        NominationsDraw.draw(c, m, view.teamMode(), x, y, w, h);
    }
}
