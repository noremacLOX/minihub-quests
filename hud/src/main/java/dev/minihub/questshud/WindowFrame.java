package dev.minihub.questshud;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The one window rectangle shared by the journal, the results / Bingo window and the admin panel, so the window never
 * changes size or position when switching between them. Derived from the screen size and the "Размер журнала" option.
 * Logical window size is W x H; draw inside a pose translated to (x, y) and scaled by scale.
 */
final class WindowFrame {
    private WindowFrame() {}

    private static final Logger LOG = LoggerFactory.getLogger("MiniHub Quests HUD/Frame");

    /** Logical window size (the journal's own units). */
    static final int W = 568;
    static final int H = 324;
    /** Space under the window for the pull-out tabs and above it for the top close tab. */
    static final int TAB_EXTRA = PullTabs.H + 24;

    record Rect(double scale, double x, double y) {
        double w() { return W * scale; }
        double h() { return H * scale; }
    }

    /** Largest window size percentage whose frame still fits the screen (5 % steps). */
    static int maxPercent(int screenW, int screenH) {
        double fitWidth = Math.max(1, screenW - 14) / (double) (night() ? NightShell.RAIL + W : W);
        double fitHeight = Math.max(1, screenH - 14) / (double) (night() ? H + NightShell.FOOT : H + TAB_EXTRA + PullTabs.TOP_EXTRA);
        int percent = (int) Math.floor(Math.min(fitWidth, fitHeight) * W / 3.74 / 5) * 5;
        return Math.max(JournalOptions.MIN_PERCENT, percent);
    }

    private static boolean night() {
        var options = QuestHud.options();
        return options != null && options.theme().night();
    }

    /**
     * Frame of the journal and the Bingo / results window. Night theme: the window is wider by the rail
     * ({@link NightShell}) and has no pull tabs above or below, so x is the content origin right of the rail;
     * the content keeps its scale unless the screen is too narrow, then everything shrinks together.
     */
    static Rect shell(int screenW, int screenH) {
        if (!night()) return of(screenW, screenH);
        var options = QuestHud.options();
        double wanted = (options == null ? 100 : options.sizePercent()) * 3.74;
        int outerW = NightShell.RAIL + W;
        int outerH = H + NightShell.FOOT;
        double fitWidth = Math.max(1, screenW - 14) / (double) outerW;
        double fitHeight = Math.max(1, screenH - 14) / (double) outerH;
        double scale = Math.min(wanted / W, Math.min(fitWidth, fitHeight));
        double x = (screenW - outerW * scale) / 2 + NightShell.RAIL * scale;
        double y = (screenH - outerH * scale) / 2;
        return new Rect(scale, x, y);
    }

    static Rect of(int screenW, int screenH) {
        var options = QuestHud.options();
        double wanted = (options == null ? 100 : options.sizePercent()) * 3.74;
        double fitWidth = Math.max(1, screenW - 14) / (double) W;
        double fitHeight = Math.max(1, screenH - 14) / (double) (H + TAB_EXTRA + PullTabs.TOP_EXTRA);
        double scale = Math.min(wanted / W, Math.min(fitWidth, fitHeight));
        double x = (screenW - W * scale) / 2;
        double y = (screenH - (H + TAB_EXTRA + PullTabs.TOP_EXTRA) * scale) / 2 + PullTabs.TOP_EXTRA * scale;
        return new Rect(scale, x, y);
    }

    private static String lastLogged = "";

    /** Logs the rectangle once per change per screen name (dev evidence that every screen uses the same frame). */
    static void log(String screen, int screenW, int screenH, Rect r) {
        String line = String.format("FRAME %s screen=%dx%d rect=%.2f,%.2f %.2fx%.2f scale=%.4f", screen, screenW, screenH, r.x(), r.y(), r.w(), r.h(), r.scale());
        if (!line.equals(lastLogged)) {
            lastLogged = line;
            LOG.info(line);
        }
    }
}
