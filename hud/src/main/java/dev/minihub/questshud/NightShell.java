package dev.minihub.questshud;

import com.mojang.blaze3d.platform.cursor.CursorTypes;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

/**
 * Window chrome of the night and gold theme (the redesign prototype) for the journal and the Bingo / results window:
 * a left rail with the brand and one nav item per page, a top bar with a state chip, the page title and a square close
 * button, and a thin footer hint. Coordinates are the window's logical units with the content origin at (0, 0): the
 * content keeps its old W x H rectangle, the rail lives at negative x and the footer under H, so pages need no changes.
 */
final class NightShell {
    private NightShell() {}

    /** Rail width left of the content (logical units). */
    static final int RAIL = 112;
    /** Height of the top bar including its 2 px black bottom border; content below it starts at y = BAR. */
    static final int BAR = 35;
    /** Footer strip under the content. */
    static final int FOOT = 16;

    static final int NIGHT_BG = 0xFF12102A;
    static final int PANEL = 0xFF1E1B40;
    static final int RAISE = 0xFF2A2758;
    static final int HOVER = 0xFF36326E;
    static final int LINE = 0xFF45408A;
    static final int INK = 0xFFF4F1FF;
    static final int MUTED = 0xFFA9A4D6;
    static JournalOptions.Accent accent() {
        var options = QuestHud.options();
        return options == null ? JournalOptions.Accent.GOLD : options.accent();
    }

    static final int GOLD = 0xFFFFC93C;
    static final int ON_GOLD = 0xFF201500;
    static final int MINT = 0xFF4ADE80;
    static final int SKY = 0xFF4CC2FF;
    static final int ROSE = 0xFFFF5D73;
    static final int BLACK = 0xFF000000;
    /** Prototype .btn:disabled fill and the dim violet of its text (also the off knob of .sw). */
    static final int DISABLED = 0xFF33305A;
    static final int DIM = 0xFF7D78B3;

    /** Button heights of the night pages: every action button, and the big START / ЕЩЁ РАЗ button. */
    static final int BTN_H = 18, BTN_GO_H = 24;
    /** Top of a button pinned to the bottom of the content or detail column (NightKit.BOTTOM - BTN_GO_H). */
    static final int ACTION_Y = 322 - BTN_GO_H;
    private static final int HIGHLIGHT = 0x14FFFFFF;
    private static final int SHADE = 0x55000000;

    /**
     * One rail entry: bottom = the tools group pinned to the bottom of the rail (settings, admin, export);
     * sub = a section of the entry above it (settings sections under Настройки), drawn indented with a smaller icon.
     */
    record Item(String id, String icon, String label, boolean bottom, boolean sub) {
        Item(String id, String icon, String label, boolean bottom) { this(id, icon, label, bottom, false); }
    }

    /** Id of the back row of a drilled rail ("‹ Настройки"); hosts handle it like any other rail id. */
    static final String BACK = "rail:back";

    /**
     * First item of a drilled rail: the parent's name after a gold back arrow, with a line under it. The rail then lists
     * only the parent's sub-sections as normal items (the main rail returns when the host stops drilling).
     */
    static Item back(String parentLabel) { return new Item(BACK, "back", parentLabel, false, false); }

    /** Gap between the back row and the first sub-section. */
    private static final int BACK_GAP = 5;

    /** State chip at the left of the top bar. */
    record Chip(String text, int color) {}

    record Box(int x, int y, int w, int h) {
        boolean contains(double mx, double my) { return mx >= x && my >= y && mx < x + w && my < y + h; }
    }

    // the prototype's CTXN: lobby sky, running match mint, finished match gold
    static final Chip LOBBY = new Chip("ЛОББИ", SKY);
    static final Chip MATCH = new Chip("ИДЁТ МАТЧ", MINT);
    static final Chip RESULTS = new Chip("МАТЧ ОКОНЧЕН", GOLD);

    static Chip phaseChip(BingoData.Phase phase) {
        return switch (phase) {
            case LOBBY -> LOBBY;
            case LIVE -> MATCH;
            case OVER -> RESULTS;
        };
    }

    // ---- window ----

    /** Shadow, outline, rail, top bar, body and footer of a window whose content is w x h. */
    static void window(GuiGraphicsExtractor g, Font font, int w, int h) {
        int left = -RAIL;
        int bottom = h + FOOT;
        g.fill(left + 4, 4, w + 4, bottom + 4, 0xB4000000); // hard offset shadow
        g.fill(left, 0, w, bottom, BLACK);
        // rail (its 2 px right border is the black underneath)
        g.fill(left + 2, 2, -2, bottom - 2, NIGHT_BG);
        g.fill(left + 2, 2, -2, 3, HIGHLIGHT);
        g.fill(left + 2, 3, left + 3, bottom - 2, HIGHLIGHT);
        g.fill(left + 2, BAR - 2, -2, BAR, BLACK); // brand underline, flush with the top bar border
        // content body and top bar
        g.fill(0, 2, w - 2, bottom - 2, PANEL);
        g.fill(0, BAR - 2, w - 2, BAR, BLACK);
        g.fill(0, 2, w - 2, 3, HIGHLIGHT);
        g.fill(0, BAR, w - 2, BAR + 1, HIGHLIGHT);
        g.fill(w - 3, BAR, w - 2, bottom - 2, SHADE);
        g.fill(0, bottom - 3, w - 2, bottom - 2, SHADE);
        // footer separator: 2 px black like every other shell border (prototype .foot border-top)
        g.fill(0, h, w - 2, h + 2, BLACK);
        brand(g, font, left + 2, 2, RAIL - 4, BAR - 4);
    }

    private static void brand(GuiGraphicsExtractor g, Font font, int x, int y, int w, int h) {
        int gx = x + 8;
        int gy = y + (h - 8) / 2;
        for (int r = 0; r < 3; r++) for (int c = 0; c < 3; c++) {
            g.fill(gx + c * 3, gy + r * 3, gx + c * 3 + 2, gy + r * 3 + 2, accent().color);
        }
        Component text = Component.literal("BINGO NIGHT").withStyle(ChatFormatting.BOLD);
        int tx = gx + 14;
        float s = Math.min(1f, (x + w - 4 - tx) / (float) Math.max(1, font.width(text)));
        g.pose().pushMatrix();
        g.pose().translate(tx, y + (h - 8 * s) / 2f).scale(s);
        g.text(font, text, 0, 0, accent().color, false);
        g.pose().popMatrix();
    }

    // ---- rail ----

    private static int step(int h, int count) {
        int room = h + FOOT - 8 - (BAR + 6);
        return Math.clamp(room / Math.max(1, count), 14, 24);
    }

    /** Rectangle of the index-th rail item (logical, x negative). */
    static Box itemBox(int h, List<Item> items, int index) {
        int step = step(h, items.size());
        int x = -RAIL + 6;
        int w = RAIL - 12;
        var item = items.get(index);
        if (!item.bottom()) {
            int before = 0;
            for (int i = 0; i < index; i++) if (!items.get(i).bottom()) before++;
            int gap = index > 0 && items.getFirst().id().equals(BACK) ? BACK_GAP : 0;
            return new Box(x, BAR + 6 + before * step + gap, w, step - 2);
        }
        int after = 0;
        for (int i = index + 1; i < items.size(); i++) if (items.get(i).bottom()) after++;
        return new Box(x, h + FOOT - 8 - (after + 1) * step, w, step - 2);
    }

    /** Id of the rail item under the mouse, or null. */
    static String hitRail(int h, List<Item> items, double mx, double my) {
        for (int i = 0; i < items.size(); i++) if (itemBox(h, items, i).contains(mx, my)) return items.get(i).id();
        return null;
    }

    /** Draws the rail items; activeId may be null. */
    static void rail(GuiGraphicsExtractor g, Font font, int h, List<Item> items, String activeId, int mx, int my) {
        rail(g, font, h, items, activeId, mx, my, false);
    }

    /** keys: the top items show their 1-9 key in a small box at the right, like the prototype's kbd badges. */
    static void rail(GuiGraphicsExtractor g, Font font, int h, List<Item> items, String activeId, int mx, int my, boolean keys) {
        int top = 0;
        for (int i = 0; i < items.size(); i++) {
            var item = items.get(i);
            var box = itemBox(h, items, i);
            boolean hover = box.contains(mx, my);
            if (item.id().equals(BACK)) {
                backRow(g, font, box, item.label(), hover);
                continue;
            }
            boolean active = item.id().equals(activeId);
            if (active) {
                g.fill(box.x(), box.y(), box.x() + box.w(), box.y() + box.h(), BLACK);
                g.fill(box.x() + 2, box.y() + 2, box.x() + box.w() - 2, box.y() + box.h() - 2, RAISE);
                g.fill(box.x() + 2, box.y() + 2, box.x() + 5, box.y() + box.h() - 2, accent().color);
                g.fill(box.x() + 5, box.y() + 2, box.x() + box.w() - 2, box.y() + 3, HIGHLIGHT);
                g.fill(box.x() + 5, box.y() + box.h() - 3, box.x() + box.w() - 2, box.y() + box.h() - 2, SHADE);
            } else if (hover) {
                g.fill(box.x(), box.y(), box.x() + box.w(), box.y() + box.h(), PANEL);
            }
            if (hover && !active) g.requestCursor(CursorTypes.POINTING_HAND);
            int size = Math.min(item.sub() ? 12 : 16, box.h() - 4);
            int ix = box.x() + (item.sub() ? 16 : 8);
            int iy = box.y() + (box.h() - size) / 2;
            if (!PullTabs.iconSized(g, item.icon(), ix, iy, size)) {
                int px = Math.max(1, size / 9);
                int off = (size - 9 * px) / 2; // centre the 9x9 fallback glyph in the icon slot
                PullTabs.icon(g, item.icon(), ix + off, iy + off, px);
            }
            int tx = ix + size + (font.width(item.label()) > 75 ? 2 : 5);
            int right = box.x() + box.w() - 3;
            if (keys && !item.bottom() && !item.sub()) top++;
            if (NightFolder.isFolder(item.id())) {
                g.text(font, "›", right - 5, box.y() + (box.h() - 8) / 2, active || hover ? INK : MUTED, false);
                right -= 8;
            } else if (keys && !item.bottom() && !item.sub() && top <= 9 && box.h() >= 12) {
                int kx = right - 9, ky = box.y() + (box.h() - 10) / 2;
                g.fill(kx, ky, kx + 10, ky + 10, LINE);
                g.fill(kx + 1, ky + 1, kx + 9, ky + 9, active ? RAISE : NIGHT_BG);
                String digit = String.valueOf(top);
                g.pose().pushMatrix();
                g.pose().translate(kx + 5 - font.width(digit) * .7f / 2f, ky + 2.5f).scale(.7f);
                g.text(font, digit, 0, 0, MUTED, false);
                g.pose().popMatrix();
                right = kx - 3;
            }
            label(g, font, item.label(), tx, box.y() + box.h() / 2, right - tx, active || hover ? INK : MUTED);
        }
    }

    /** Back row of a drilled rail: gold chevron, the parent's name in bold ink, a line under the row. */
    private static void backRow(GuiGraphicsExtractor g, Font font, Box box, String label, boolean hover) {
        if (hover) {
            g.fill(box.x(), box.y(), box.x() + box.w(), box.y() + box.h(), PANEL);
            g.requestCursor(CursorTypes.POINTING_HAND);
        }
        // pixel chevron "‹", 4 wide and 7 high, 2 px strokes
        int cx = box.x() + 9;
        int cy = box.y() + box.h() / 2;
        for (int i = 0; i < 4; i++) {
            g.fill(cx + i, cy - i - 1, cx + i + 2, cy - i, accent().color);
            g.fill(cx + i, cy + i, cx + i + 2, cy + i + 1, accent().color);
        }
        int tx = box.x() + 20;
        Component text = Component.literal(label == null ? "" : label).withStyle(ChatFormatting.BOLD);
        int room = box.x() + box.w() - 3 - tx;
        float s = Math.min(1f, room / (float) Math.max(1, font.width(text)));
        if (s < .62f) {
            s = .62f;
            String cut = font.plainSubstrByWidth(label, Math.max(0, Math.round(room / s) - font.width("…") - 6)) + "…";
            text = Component.literal(cut).withStyle(ChatFormatting.BOLD);
        }
        g.pose().pushMatrix();
        g.pose().translate(tx, cy - 4 * s).scale(s);
        g.text(font, text, 0, 0, hover ? accent().color : INK, false);
        g.pose().popMatrix();
        int ly = box.y() + box.h() + (2 + BACK_GAP) / 2; // middle of the gap before the first sub-section
        g.fill(box.x() + 2, ly, box.x() + box.w() - 2, ly + 1, LINE);
    }

    /** Text vertically centred on cy, shrunk to 62 % and then cut with an ellipsis to fit width. */
    static void label(GuiGraphicsExtractor g, Font font, String text, int x, int cy, int width, int color) {
        float s = Math.min(1f, width / (float) Math.max(1, font.width(text)));
        if (s < .7f) {
            s = .7f;
            text = font.plainSubstrByWidth(text, Math.max(0, Math.round(width / s) - font.width("…"))) + "…";
        }
        g.pose().pushMatrix();
        g.pose().translate(x, cy - 4 * s).scale(s);
        g.text(font, text, 0, 0, color, false);
        g.pose().popMatrix();
    }

    // ---- top bar ----

    static Box closeBox(int w) { return new Box(w - 26, 8, 19, 19); }

    static Box chipBox(Font font, Chip chip) {
        return new Box(8, 9, font.width(Component.literal(chip.text()).withStyle(ChatFormatting.BOLD)) + 10, 17);
    }

    static Box backBox(Font font, Chip chip) {
        var c = chipBox(font, chip);
        return new Box(c.x() + c.w() + 6, 8, 19, 19);
    }

    /**
     * Chip, optional back button, bold title (shrunk / cut so it ends before titleRight) and the close button.
     * Draw after the window and before nothing else covers the bar.
     */
    static void header(GuiGraphicsExtractor g, Font font, int w, Chip chip, String title, boolean back, int titleRight,
            int mx, int my) {
        var c = chipBox(font, chip);
        g.fill(c.x(), c.y(), c.x() + c.w(), c.y() + c.h(), BLACK); // 2 px black ring like every prototype box
        g.fill(c.x() + 2, c.y() + 2, c.x() + c.w() - 2, c.y() + c.h() - 2, chip.color());
        g.fill(c.x() + 2, c.y() + 2, c.x() + c.w() - 2, c.y() + 3, 0x40FFFFFF);
        g.text(font, Component.literal(chip.text()).withStyle(ChatFormatting.BOLD), c.x() + 5, c.y() + 5, NIGHT_BG, false);
        int tx = c.x() + c.w() + 8;
        if (back) {
            var b = backBox(font, chip);
            boolean hover = b.contains(mx, my);
            square(g, b, hover);
            if (!PullTabs.iconSized(g, "back", b.x() + 3, b.y() + 3, 13)) {
                g.text(font, "<", b.x() + 7, b.y() + 6, INK, false);
            }
            if (hover) g.requestCursor(CursorTypes.POINTING_HAND);
            tx = b.x() + b.w() + 8;
        }
        if (title != null && !title.isEmpty() && titleRight - tx >= 24) { // no room: skip it rather than draw a lone "…"
            Component text = Component.literal(title).withStyle(ChatFormatting.BOLD);
            int room = titleRight - tx;
            int width = font.width(text);
            if (width <= room) g.text(font, text, tx, 13, INK, false);
            else {
                float s = Math.max(.7f, room / (float) width);
                String shown = title;
                if (width * s > room) {
                    while (shown.length() > 1 && font.width(Component.literal(shown + "…").withStyle(ChatFormatting.BOLD)) * s > room) {
                        shown = shown.substring(0, shown.length() - 1);
                    }
                    shown += "…";
                }
                g.pose().pushMatrix();
                g.pose().translate(tx, 17 - 4 * s).scale(s);
                g.text(font, Component.literal(shown).withStyle(ChatFormatting.BOLD), 0, 0, INK, false);
                g.pose().popMatrix();
            }
        }
        var x = closeBox(w);
        boolean hover = x.contains(mx, my);
        square(g, x, hover);
        int color = hover ? ROSE : INK;
        int cx = x.x() + 5;
        int cy = x.y() + 5;
        for (int i = 0; i < 9; i++) {
            g.fill(cx + i, cy + i, cx + i + 1, cy + i + 1, color);
            g.fill(cx + 8 - i, cy + i, cx + 9 - i, cy + i + 1, color);
        }
        for (int i = 0; i < 8; i++) {
            g.fill(cx + i + 1, cy + i, cx + i + 2, cy + i + 1, color);
            g.fill(cx + 7 - i, cy + i, cx + 8 - i, cy + i + 1, color);
        }
        if (hover) g.requestCursor(CursorTypes.POINTING_HAND);
    }

    private static void square(GuiGraphicsExtractor g, Box b, boolean hover) {
        g.fill(b.x(), b.y(), b.x() + b.w(), b.y() + b.h(), BLACK);
        g.fill(b.x() + 2, b.y() + 2, b.x() + b.w() - 2, b.y() + b.h() - 2, hover ? HOVER : NIGHT_BG);
        g.fill(b.x() + 2, b.y() + 2, b.x() + b.w() - 2, b.y() + 3, 0x24FFFFFF);
    }

    /** Muted hint on the footer strip at the left, an optional accent message at the right. */
    static void footer(GuiGraphicsExtractor g, Font font, int w, int h, String hint, String message) {
        int y = h + 5;
        float s = .8f;
        int mw = 0;
        if (message != null && !message.isEmpty()) { // long notices are cut so they never cover the hint or reach the rail
            int hw = hint == null || hint.isEmpty() ? 0 : Math.round(font.width(hint) * s) + 12;
            int room = Math.max((w - 16) * 2 / 5, w - 16 - hw);
            message = NightKit.fit(font, message, Math.round(room / s));
            mw = Math.round(font.width(message) * s);
        }
        if (hint != null && !hint.isEmpty()) {
            if (mw > 0) hint = NightKit.fit(font, hint, Math.round((w - 28 - mw) / s));
            g.pose().pushMatrix();
            g.pose().translate(8, y).scale(s);
            g.text(font, hint, 0, 0, MUTED, false);
            g.pose().popMatrix();
        }
        if (mw > 0) {
            g.pose().pushMatrix();
            g.pose().translate(w - 8 - mw, y).scale(s);
            g.text(font, message, 0, 0, accent().color, false);
            g.pose().popMatrix();
        }
    }

    /** Footer hint: the window keys (Esc always closes; our open key too when it is bound). */
    static String closeHint(boolean openKeyCloses) {
        return (openKeyCloses ? QuestHud.menuKeys() + " или " : "") + "Esc · закрыть";
    }

    // ---- shared widgets ----

    /**
     * Prototype .btn: raised box with a 2 px black outline and inset bevel; primary = gold, start = mint, danger = .btn.bad.
     * Disabled (.btn:disabled): flat dark violet with dim text, no bevel and no hover, whatever the style.
     */
    static void button(GuiGraphicsExtractor g, Font font, int x, int y, int w, int h, String label, Style style,
            boolean enabled, boolean hover) {
        int fill = !enabled ? DISABLED : switch (style) {
            case PRIMARY -> hover ? accent().hover : accent().color;
            case START -> hover ? 0xFF6BE899 : MINT;
            case DANGER -> hover ? 0xFF6E2838 : 0xFF5A1F2C;
            case PLAIN -> hover ? HOVER : RAISE;
        };
        if (enabled && hover) g.requestCursor(com.mojang.blaze3d.platform.cursor.CursorTypes.POINTING_HAND);
        int ring = w >= 14 && h >= 12 ? 2 : 1;
        g.fill(x, y, x + w, y + h, BLACK);
        g.fill(x + ring, y + ring, x + w - ring, y + h - ring, fill);
        if (enabled) WindowArt.bevel(g, x + ring - 1, y + ring - 1, w - 2 * (ring - 1), h - 2 * (ring - 1));
        if (label == null || label.isEmpty()) return;
        boolean strong = enabled && (style == Style.PRIMARY || style == Style.START);
        Component text = strong ? Component.literal(label).withStyle(ChatFormatting.BOLD) : Component.literal(label);
        int color = !enabled ? DIM : strong ? (style == Style.START ? 0xFF0B2A17 : ON_GOLD)
            : style == Style.DANGER ? 0xFFFFD0D6 : INK;
        int tw = font.width(text);
        float s = Math.min(1f, (w - 6f) / Math.max(1, tw));
        g.pose().pushMatrix();
        g.pose().translate(x + (w - tw * s) / 2f, y + (h - 8 * s) / 2f).scale(s);
        g.text(font, text, 0, 0, color, false);
        g.pose().popMatrix();
    }

    /** DANGER = prototype .btn.bad (dark red, light pink text) for Удалить / Сбросить / Завершить. */
    enum Style { PLAIN, PRIMARY, START, DANGER }

    /** Prototype section heading: small muted capitals with letter spacing ("КОМАНДЫ · НАЖМИ, ЧТОБЫ СЕСТЬ"). */
    static int heading(GuiGraphicsExtractor g, Font font, String text, int x, int y, int color) {
        String upper = text.toUpperCase(java.util.Locale.ROOT);
        float s = .8f;
        int cx = 0;
        g.pose().pushMatrix();
        g.pose().translate(x, y + 1).scale(s);
        for (int i = 0; i < upper.length(); i++) {
            String ch = upper.substring(i, i + 1);
            g.text(font, ch, cx, 0, color, false);
            cx += font.width(ch) + 1;
        }
        g.pose().popMatrix();
        return Math.round(cx * s);
    }
}
