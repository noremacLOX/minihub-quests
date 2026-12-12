package dev.minihub.questshud;

import java.util.UUID;

/**
 * Tiny drawing surface used by the task D tabs (nominations, race, chaos). The game implements it
 * over GuiGraphicsExtractor ({@link NominationMcCanvas}); an offline harness can implement it over Java2D.
 */
interface NominationCanvas {
    int width(String text);
    void fill(int x1, int y1, int x2, int y2, int argb);
    void text(String text, int x, int y, int argb);
    /** Player head, falls back to a coloured square. */
    void head(UUID player, int x, int y, int size);
    /** 16x16 item sprite by registry id. */
    void icon(String itemId, int x, int y);
    void clip(int x1, int y1, int x2, int y2);
    void unclip();
    void tip(String text);
    int ink();
    int muted();
    int accent();
    int card();
    int line();
    int paper();

    /** Localised item name, falls back to the id. */
    default String itemName(String itemId) { return itemId; }

    /** Localised entity type name, falls back to the id. */
    default String entityName(String id) { return id; }

    default int lineHeight() { return 9; }

    default void frame(int x, int y, int w, int h, int fill, int border) {
        fill(x, y, x + w, y + h, border);
        fill(x + 1, y + 1, x + w - 1, y + h - 1, fill);
    }

    /** Straight line drawn with small squares, thickness in px. */
    default void stroke(int x1, int y1, int x2, int y2, int argb, int thick) {
        int dx = Math.abs(x2 - x1), dy = Math.abs(y2 - y1);
        int steps = Math.max(dx, dy);
        int half = thick / 2;
        if (steps == 0) { fill(x1 - half, y1 - half, x1 - half + thick, y1 - half + thick, argb); return; }
        for (int i = 0; i <= steps; i++) {
            int px = x1 + Math.round((x2 - x1) * (float) i / steps);
            int py = y1 + Math.round((y2 - y1) * (float) i / steps);
            fill(px - half, py - half, px - half + thick, py - half + thick, argb);
        }
    }

    /** Cuts text with an ellipsis so it fits maxW. */
    default String fit(String s, int maxW) {
        if (width(s) <= maxW) return s;
        String dots = "…";
        int n = s.length();
        while (n > 0 && width(s.substring(0, n) + dots) > maxW) n--;
        return n <= 0 ? "" : s.substring(0, n) + dots;
    }
}
