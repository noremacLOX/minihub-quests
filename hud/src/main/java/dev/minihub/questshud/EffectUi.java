package dev.minihub.questshud;

import net.minecraft.client.gui.GuiGraphicsExtractor;

/** Window frame geometry of the effects screens; same art and cut as the admin panel. Controls come from {@link AdminUi}. */
final class EffectUi {
    record Box(int x, int y, int w, int h) {
        boolean contains(double mx, double my) { return mx >= x && my >= y && mx < x + w && my < y + h; }
    }

    static final int WIDTH = 568;
    static final int FRAME_HEIGHT = 342;
    static final int CUT_FROM = 35;
    static final int CUT_TO = 62;
    static final int HEIGHT = FRAME_HEIGHT - (CUT_TO - CUT_FROM);
    static final int CONTENT_OFFSET = 18 - (CUT_TO - CUT_FROM);

    private EffectUi() {}

    /** Shadow and frame art for the given theme. */
    static void frame(GuiGraphicsExtractor g, MenuTheme theme) {
        WindowArt.frame(g, theme, HEIGHT);
    }
}
