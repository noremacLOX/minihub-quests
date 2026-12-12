package dev.minihub.questshud;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/** Cells per team over time plus the event feed (idea 11). Layout lives in RaceDraw. */
public final class RacePanel implements ItogiPanel {
    private final RaceDraw draw = new RaceDraw();

    @Override public String icon() { return "📈"; }
    @Override public String title() { return "Лента"; }
    @Override public void reset(ItogiView view) { draw.reset(); }
    @Override public void extract(GuiGraphicsExtractor g, ItogiView view, int x, int y, int w, int h, int mouseX, int mouseY, float tick) {
        draw.draw(new NominationMcCanvas(g, view), view.match(), x, y, w, h, mouseX, mouseY);
    }
    @Override public boolean click(ItogiView view, double mouseX, double mouseY, int button) {
        if (button != InputConstants.MOUSE_BUTTON_LEFT) return false;
        int t = draw.clickAt(mouseX, mouseY);
        if (t < 0) return false;
        view.openMapAt(t);
        return true;
    }
    @Override public boolean scroll(ItogiView view, double mouseX, double mouseY, double amount) {
        return draw.scroll(mouseX, mouseY, amount);
    }
}
