package dev.minihub.mapslot.client;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/** The pointer card: big arrow on one side, target and distance, then chest or "dig here" (one or two lines). */
public final class MapPointer {
    public static final Card SAMPLE = new Card("↗", "Клад · 28 бл.", "сундук на 3 бл. ниже", false);
    private static final int PAD = 5;
    private static final String JOIN = " · ";

    /** arrow may be null (you are at the target); second may be null (nothing more to say). */
    public record Card(String arrow, String first, String second, boolean near) {}

    /** Screen rectangle the card covered: left, top, right, bottom. */
    public record Box(int left, int top, int right, int bottom) {
        public boolean contains(double x, double y) {
            return x >= left && x < right && y >= top && y < bottom;
        }

        public int width() { return right - left; }
        public int height() { return bottom - top; }
    }

    public static Box draw(GuiGraphicsExtractor g, Font font, Card card, MapPointerOptions options) {
        return draw(g, font, card, options, g.guiWidth(), g.guiHeight());
    }

    /** Draws as if on a screen of the given size (used by the miniature preview in the journal page). */
    public static Box draw(GuiGraphicsExtractor g, Font font, Card card, MapPointerOptions options, int screenW, int screenH) {
        boolean two = options.twoLines && card.second() != null;
        String first = !two && card.second() != null ? card.first() + JOIN + card.second() : card.first();
        String second = two ? card.second() : null;
        boolean right = options.rightAligned();
        int arrowColumn = card.arrow() == null ? 0 : font.width(card.arrow()) * 2 + 6;
        int textWidth = Math.max(font.width(first), second == null ? 0 : font.width(second));
        int width = PAD + arrowColumn + textWidth + PAD;
        int height = second == null ? 19 : 31;
        float scale = options.scale();
        int screenWidth = Math.round(width * scale);
        int screenHeight = Math.round(height * scale);
        int left = options.left(screenW, screenWidth);
        int top = options.top(screenH, screenHeight);

        g.pose().pushMatrix();
        g.pose().translate(left, top);
        g.pose().scale(scale, scale);
        int accent = card.near() ? 0xFFFFD84A : 0xFFE6BE72;
        g.fill(0, 0, width, height, 0xB4101018);
        if (right) g.fill(width - 1, 0, width, height, accent);
        else g.fill(0, 0, 1, height, accent);
        int textLeft = right ? PAD : PAD + arrowColumn;
        int textRight = textLeft + textWidth;
        if (card.arrow() != null) {
            g.pose().pushMatrix();
            g.pose().translate(right ? width - PAD - arrowColumn + 6 : PAD, (height - 16) / 2f);
            g.pose().scale(2, 2);
            g.text(font, card.arrow(), 0, 0, 0xFFFFD84A, true);
            g.pose().popMatrix();
        }
        int firstColor = 0xFFFFFFFF;
        int secondColor = card.near() ? 0xFFFFD84A : 0xFFC8D2DC;
        g.text(font, first, right ? textRight - font.width(first) : textLeft, PAD, firstColor, true);
        if (second != null) g.text(font, second, right ? textRight - font.width(second) : textLeft, PAD + 12, secondColor, true);
        g.pose().popMatrix();
        return new Box(left, top, left + screenWidth, top + screenHeight);
    }

    private MapPointer() {}
}
