package dev.minihub.questshud;

/**
 * Tiny drawing surface used by the statistics and history panels (task C). It has no Minecraft types so the same
 * layout code can be rendered offline for checks; {@link StatsCanvasMc} wraps the real GUI graphics.
 */
interface StatsCanvas {
    void fill(int x0, int y0, int x1, int y1, int argb);
    /** size 1 = normal font. */
    void text(String text, int x, int y, int argb, float size);
    int width(String text, float size);

    /** Item icon of a registry id, size px square. Offline renders draw a coloured placeholder. */
    default void item(String registryId, int x, int y, int size) {
        fill(x + 1, y + 1, x + size - 1, y + size - 1, 0xFF8A8F9C);
    }

    default void text(String text, int x, int y, int argb) { text(text, x, y, argb, 1f); }
    default int width(String text) { return width(text, 1f); }

    default void box(int x, int y, int w, int h, int fillArgb, int borderArgb) {
        fill(x + 1, y + 1, x + w - 1, y + h - 1, fillArgb);
        fill(x, y, x + w, y + 1, borderArgb);
        fill(x, y + h - 1, x + w, y + h, borderArgb);
        fill(x, y + 1, x + 1, y + h - 1, borderArgb);
        fill(x + w - 1, y + 1, x + w, y + h - 1, borderArgb);
    }

    /** Text cut with an ellipsis so it fits maxWidth. */
    default String fit(String text, int maxWidth, float size) {
        if (width(text, size) <= maxWidth) return text;
        String cut = text;
        while (cut.length() > 1 && width(cut + "…", size) > maxWidth) cut = cut.substring(0, cut.length() - 1);
        return cut + "…";
    }
}
