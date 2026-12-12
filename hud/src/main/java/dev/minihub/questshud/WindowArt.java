package dev.minihub.questshud;

import dev.minihub.questshud.MenuTheme.Tone;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;

/** The operator-frame art and centered header title shared by the admin panel, effect editor, journal and Bingo window. */
final class WindowArt {
    static final int WIDTH = 568;
    static final int FRAME_HEIGHT = 342;
    static final int CUT_FROM = 35;
    static final int CUT_TO = 62;
    /** Top of the inner body (just under the header band). */
    static final int BODY_TOP = 38;
    private static final Identifier FRAME = Identifier.fromNamespaceAndPath("minihub_quests_hud", "textures/journal/operator-frame.png");
    private static final Identifier THEMED = Identifier.fromNamespaceAndPath("minihub_quests_hud", "textures/journal/operator-frame-themes.png");

    private WindowArt() {}

    /** Shadow and frame art for the theme, stretched (below the header band only) to the window height. */
    static void frame(GuiGraphicsExtractor g, MenuTheme theme, int height) {
        if (theme.night()) {
            nightFrame(g, theme, height);
            return;
        }
        g.fill(5, 7, WIDTH + 3, height + 4, 0xA5150C07);
        boolean light = theme == MenuTheme.LIGHT;
        Identifier texture = light ? FRAME : THEMED;
        float v = light ? 0 : theme.frameRow() / 4f;
        float span = light ? 1 : .25f;
        g.blit(texture, 0, 0, WIDTH, CUT_FROM, 0, 1, v, v + span * CUT_FROM / FRAME_HEIGHT);
        g.blit(texture, 0, CUT_FROM, WIDTH, height, 0, 1, v + span * CUT_TO / FRAME_HEIGHT, v + span);
    }

    /**
     * The night and gold window of the prototype, drawn without a texture: hard offset shadow, 2 px black outline,
     * 2 px inset highlight (light top-left, dark bottom-right), a dark header band closed by a black line.
     */
    static void nightFrame(GuiGraphicsExtractor g, MenuTheme theme, int height) {
        g.fill(4, 4, WIDTH + 4, height + 4, 0xB4000000);
        g.fill(0, 0, WIDTH, height, 0xFF000000);
        g.fill(2, 2, WIDTH - 2, height - 2, theme.swatchColor(Tone.PAPER));
        g.fill(2, 2, WIDTH - 2, CUT_FROM - 2, theme.swatchColor(Tone.HEADER));
        g.fill(2, CUT_FROM - 2, WIDTH - 2, CUT_FROM, 0xFF000000);
        // inset bevel of the body (below the header) and of the header
        g.fill(2, CUT_FROM, WIDTH - 2, CUT_FROM + 2, 0x1CFFFFFF);
        g.fill(2, CUT_FROM + 2, 4, height - 4, 0x1CFFFFFF);
        g.fill(WIDTH - 4, CUT_FROM + 2, WIDTH - 2, height - 2, 0x66000000);
        g.fill(4, height - 4, WIDTH - 4, height - 2, 0x66000000);
        g.fill(2, 2, WIDTH - 2, 4, 0x1CFFFFFF);
        g.fill(2, 4, 4, CUT_FROM - 4, 0x1CFFFFFF);
    }

    /** Dimmed game backdrop behind a window; night theme uses the prototype's blue-violet veil instead of the brown one. */
    static void backdrop(GuiGraphicsExtractor g, MenuTheme theme, int width, int height, int top, int bottom) {
        if (theme.night()) g.fillGradient(0, 0, width, height, 0x990A0820, 0xBA06051A);
        else g.fillGradient(0, 0, width, height, top, bottom);
    }

    /** True when the live client options select the night theme (for static draw helpers that get no theme). */
    static boolean night() {
        var options = QuestHud.options();
        return options != null && options.theme().night();
    }

    /**
     * Bordered gradient box shared by the screens. Other themes: 1 px border, vertical gradient. Night: black outline
     * (a gold border stays gold), 2 px on boxes big enough, plus the inset bevel.
     */
    static void box(GuiGraphicsExtractor g, boolean night, int x, int y, int w, int h, int border, int top, int bottom) {
        if (!night) {
            g.fill(x, y, x + w, y + h, border);
            g.fillGradient(x + 1, y + 1, x + w - 1, y + h - 1, top, bottom);
            return;
        }
        boolean gold = border == MenuTheme.NIGHT.swatchColor(Tone.EMPHASIS);
        g.fill(x, y, x + w, y + h, gold ? border : 0xFF000000);
        // the prototype outlines every box with 2 px; only tiny controls keep a 1 px ring
        int ring = w >= 18 && h >= 14 ? 2 : 1;
        g.fillGradient(x + ring, y + ring, x + w - ring, y + h - ring, top, bottom);
        bevel(g, x + ring - 1, y + ring - 1, w - 2 * (ring - 1), h - 2 * (ring - 1));
    }

    /** Inset bevel for small night-theme controls: light top-left edge, dark bottom-right edge, inside the box. */
    static void bevel(GuiGraphicsExtractor g, int x, int y, int w, int h) {
        if (w < 5 || h < 5) return;
        g.fill(x + 1, y + 1, x + w - 1, y + 2, 0x24FFFFFF);
        g.fill(x + 1, y + 2, x + 2, y + h - 1, 0x24FFFFFF);
        g.fill(x + 2, y + h - 2, x + w - 1, y + h - 1, 0x55000000);
        g.fill(x + w - 2, y + 2, x + w - 1, y + h - 2, 0x55000000);
    }

    /** Large white title centered in the window; shrinks and moves only when it would run into [left, right]. */
    static void title(GuiGraphicsExtractor g, Font font, MenuTheme theme, String text, int left, int right) {
        float size = Math.min(1.8f, (right - left) / (float) Math.max(1, font.width(text)));
        int w = Math.round(font.width(text) * size);
        int x = Math.clamp((WIDTH - w) / 2, left, Math.max(left, right - w));
        int y = 9 + Math.round((1.8f - size) * 4);
        int color = theme.shade(0xFFFFF1D4, Tone.TITLE);
        int drop = theme.night() ? 2 : 1;
        for (int pass = 0; pass < 2; pass++) {
            g.pose().pushMatrix();
            g.pose().translate(x + drop * (1 - pass), y + drop * (1 - pass)).scale(size);
            g.text(font, text, 0, 0, pass == 0 ? (theme.night() ? 0xFF000000 : 0xFF301C11) : color, false);
            g.pose().popMatrix();
        }
    }
}

