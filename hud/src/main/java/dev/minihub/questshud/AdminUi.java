package dev.minihub.questshud;

import dev.minihub.questshud.MenuTheme.Tone;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;
import java.util.function.IntUnaryOperator;
import net.minecraft.client.gui.Font;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/**
 * Immediate-mode toolkit of the operator panel: draws controls in the panel's logical coordinates and remembers their
 * hit areas for the next click. Numbers are steppers (◀ ▶, Shift for big steps) and can still be typed; text fields
 * (names, search) take any characters. Colours come from the menu theme only.
 */
final class AdminUi {
    private static final int INK = 0xFF31261B, FADED = 0xFF66523B, OLIVE = 0xFF455C2B, PALE = 0xFFFFF1D4, RUST = 0xFF8B442E;

    record Hit(int x, int y, int w, int h, Runnable run) {
        boolean has(double mx, double my) { return mx >= x && my >= y && mx < x + w && my < y + h; }
    }

    GuiGraphicsExtractor g;
    Font font;
    MenuTheme theme = MenuTheme.LIGHT;
    double mx, my;
    private final List<Hit> hits = new ArrayList<>();

    // the field that takes typed characters
    private String focusId = "";
    private final StringBuilder buffer = new StringBuilder();
    private Consumer<String> commit;
    private boolean numeric;
    private int maxLength;
    private int caretBlink;
    /** A numeric field was just focused: its text counts as selected, the first typed digit replaces it. */
    private boolean selectAll;

    record Scroller(int x, int y, int w, int h, int total, int rows, IntSupplier get, IntConsumer set) {
        int max() { return Math.max(0, total - rows); }
        int barH() { return Math.max(12, h * rows / Math.max(1, total)); }
    }

    private final List<Scroller> scrollers = new ArrayList<>();
    private Scroller dragging;

    void begin(GuiGraphicsExtractor graphics, Font f, MenuTheme t, double mouseX, double mouseY) {
        g = graphics;
        font = f;
        theme = t;
        mx = mouseX;
        my = mouseY;
        hits.clear();
        scrollers.clear();
        caretBlink++;
    }

    // ---- colours ----
    int ink() { return theme.shade(INK, Tone.TEXT); }
    int muted() { return theme.shade(FADED, Tone.MUTED); }
    int accent() { return theme.shade(OLIVE, Tone.EMPHASIS); }
    int title() { return theme.shade(PALE, Tone.TITLE); }
    /** Label colour on an ACTION fill: the light title colour, but dark ink on the gold of the night theme. */
    int onAction() { return theme.shade(PALE, Tone.ON_ACTION); }
    int warn() { return theme.shade(RUST, Tone.WARNING); }
    int line() { return theme.shade(0xFFC2AB7E, Tone.LINE); }
    int card() { return theme.shade(0xFFFCEDCE, Tone.CARD); }
    int card2() { return theme.shade(0xFFEEDCB5, Tone.CARD); }
    int selected() { return theme.shade(0xFFDCDDAF, Tone.SELECTED); }
    int action() { return theme.shade(0xFF5C7535, Tone.ACTION); }
    int actionDark() { return theme.shade(0xFF30461F, Tone.ACTION); }
    int field() { return theme.night() ? theme.swatchColor(Tone.HEADER) : theme.shade(0xFFFFF2D5, Tone.CARD); }
    int field2() { return theme.night() ? theme.swatchColor(Tone.HEADER) : theme.shade(0xFFF1DFB7, Tone.CARD); }
    /** Border of an active (gold-filled) control: black outline in the night theme, the accent colour otherwise. */
    int activeBorder() { return theme.night() ? 0xFF000000 : accent(); }

    // ---- drawing ----
    void panel(int x, int y, int w, int h, int border, int top, int bottom) {
        WindowArt.box(g, theme.night(), x, y, w, h, border, top, bottom);
    }

    void box(int x, int y, int w, int h) {
        if (theme.night()) NightKit.card(g, x, y, w, h, NightShell.RAISE);
        else panel(x, y, w, h, line(), card(), card2());
    }

    /** Area a modal veil covers, in the host's draw space; the night host widens it over the rail and footer. */
    int dimX0 = 0, dimY0 = -20, dimX1 = 568, dimY1 = 340;

    void dim(int color) { g.fill(dimX0, dimY0, dimX1, dimY1, color); }

    /** Box of a modal dialog: night = body colour with a hard offset shadow, like the prototype's .modal .box. */
    void modalBox(int x, int y, int w, int h) {
        if (!theme.night()) {
            box(x, y, w, h);
            return;
        }
        g.fill(x + 4, y + 4, x + w + 4, y + h + 4, 0x99000000);
        NightKit.card(g, x, y, w, h, NightShell.PANEL);
    }

    /**
     * Night footer of a window whose content is w x h: muted hint at the left, a status at the right in its own colour
     * (NightShell.footer only knows gold). Long texts are cut so the two never meet.
     */
    static void footer(GuiGraphicsExtractor g, Font font, int w, int h, String hint, String status, int color) {
        if (status == null || status.isEmpty() || color == NightShell.GOLD) {
            NightShell.footer(g, font, w, h, hint, status);
            return;
        }
        float s = .8f;
        int y = h + 5;
        int hw = hint == null || hint.isEmpty() ? 0 : Math.round(font.width(hint) * s) + 12;
        int room = Math.max((w - 16) * 2 / 5, w - 16 - hw);
        String shown = NightKit.fit(font, status, Math.round(room / s));
        int mw = Math.round(font.width(shown) * s);
        NightShell.footer(g, font, w, h, hint == null || hint.isEmpty() ? "" : NightKit.fit(font, hint, Math.round((w - 28 - mw) / s)), "");
        g.pose().pushMatrix();
        g.pose().translate(w - 8 - mw, y).scale(s);
        g.text(font, shown, 0, 0, color, false);
        g.pose().popMatrix();
    }

    /** Night: dark input well (2 px black ring, rail colour inside), a 1 px gold ring outside while focused. */
    private void well(int x, int y, int w, int h, boolean focus) {
        g.fill(x, y, x + w, y + h, NightShell.BLACK);
        g.fill(x + 2, y + 2, x + w - 2, y + h - 2, NightShell.NIGHT_BG);
        g.fill(x + 2, y + 2, x + w - 2, y + 3, 0x55000000); // sunk: shade on the top inner edge
        if (focus) NightKit.ring(g, x - 1, y - 1, w + 2, h + 2, 1, NightShell.GOLD);
    }

    /** Section heading: night = muted letter-spaced capitals (NightShell.heading), other themes = ink text at size. */
    void heading(String s, int x, int y, float size) {
        if (theme.night()) NightShell.heading(g, font, s, x, y, NightShell.MUTED);
        else text(s, x, y, size, ink());
    }

    /** Card or dialog title: night = bold ink fitted to w (NightKit.title), other themes = ink text at size. */
    void title(String s, int x, int y, int w, float size) {
        if (theme.night()) NightKit.title(g, font, s, x, y, w, NightShell.INK);
        else text(s, x, y, size, ink());
    }

    boolean over(int x, int y, int w, int h) { return mx >= x && my >= y && mx < x + w && my < y + h; }

    void text(String s, int x, int y, int color) { g.text(font, s, x, y, color, false); }

    void text(String s, int x, int y, float size, int color) {
        g.pose().pushMatrix();
        g.pose().translate(x, y).scale(size);
        g.text(font, s, 0, 0, color, false);
        g.pose().popMatrix();
    }

    void center(String s, int cx, int y, int color) { g.text(font, s, cx - font.width(s) / 2, y, color, false); }

    String fit(String s, int width) {
        if (font.width(s) <= width) return s;
        String cut = s;
        while (cut.length() > 1 && font.width(cut + "…") > width) cut = cut.substring(0, cut.length() - 1);
        return cut + "…";
    }

    /** Wrapped paragraph, at most {@code lines} lines. */
    void paragraph(String s, int x, int y, int width, int lines, int color) {
        var split = font.split(net.minecraft.network.chat.Component.literal(s), width);
        for (int i = 0; i < Math.min(lines, split.size()); i++) g.text(font, split.get(i), x, y + i * 9, color, false);
    }

    void hit(int x, int y, int w, int h, Runnable run) { hits.add(new Hit(x, y, w, h, run)); }

    boolean click(double x, double y) {
        for (int i = hits.size() - 1; i >= 0; i--) {
            var hit = hits.get(i);
            if (hit.has(x, y)) {
                if (!focusId.isEmpty()) commitFocus();
                hit.run.run();
                return true;
            }
        }
        if (!focusId.isEmpty()) commitFocus();
        return false;
    }

    // ---- controls ----
    void button(int x, int y, int w, int h, String label, boolean active, boolean enabled, Runnable run) {
        boolean hover = enabled && over(x, y, w, h);
        active = active && enabled;
        if (theme.night()) {
            NightShell.button(g, font, x, y, w, h, label, active ? NightShell.Style.PRIMARY : NightShell.Style.PLAIN, enabled, hover);
            if (hover) g.requestCursor(com.mojang.blaze3d.platform.cursor.CursorTypes.POINTING_HAND);
            if (enabled) hit(x, y, w, h, run);
            return;
        }
        panel(x, y, w, h, active ? activeBorder() : theme.shade(0xFFB49D76, Tone.LINE),
            active ? hover ? theme.shade(0xFF708D42, Tone.ACTION) : action() : hover ? theme.shade(0xFFF7E9CA, Tone.CARD) : theme.shade(0xFFE3D1AC, Tone.CARD),
            active ? actionDark() : theme.shade(0xFFCEB88D, Tone.CARD));
        center(fit(label, w - 4), x + w / 2, y + (h - 8) / 2, !enabled ? theme.shade(0xFF9A8A6C, Tone.MUTED) : active ? onAction() : ink());
        if (enabled) hit(x, y, w, h, run);
    }

    /** Small selectable label; returns its width so that rows of chips can be laid out. */
    int chip(int x, int y, String label, boolean active, Runnable run) {
        int w = font.width(label) + 10;
        if (theme.night()) {
            NightKit.chip(g, font, x, y, label, active, over(x, y, w, 13));
            hit(x, y, w, 13, run);
            return w + 3;
        }
        button(x, y, w, 13, label, active, true, run);
        return w + 3;
    }

    /** On/off switch with a "вкл"/"выкл" label to its right. */
    void sw(int x, int y, boolean on, Runnable toggle) {
        if (theme.night()) {
            boolean hover = over(x, y, 30 + font.width(on ? "вкл" : "выкл") + 6, 14);
            g.fill(x, y, x + 30, y + 14, NightShell.BLACK);
            g.fill(x + 2, y + 2, x + 28, y + 12, on ? NightShell.GOLD : hover ? NightShell.HOVER : NightShell.NIGHT_BG);
            int knob = on ? x + 18 : x + 4;
            g.fill(knob, y + 4, knob + 8, y + 10, on ? NightShell.ON_GOLD : NightShell.MUTED);
            text(on ? "вкл" : "выкл", x + 34, y + 3, on ? NightShell.GOLD : NightShell.MUTED);
            if (hover) g.requestCursor(com.mojang.blaze3d.platform.cursor.CursorTypes.POINTING_HAND);
            hit(x, y, 30 + font.width(on ? "вкл" : "выкл") + 6, 14, toggle);
            return;
        }
        panel(x, y, 30, 14, on ? activeBorder() : theme.shade(0xFFB49D76, Tone.LINE), on ? action() : theme.shade(0xFFE3D1AC, Tone.CARD), on ? actionDark() : theme.shade(0xFFCEB88D, Tone.CARD));
        int knob = on ? x + 17 : x + 2;
        g.fill(knob, y + 2, knob + 11, y + 12, on ? onAction() : muted());
        text(on ? "вкл" : "выкл", x + 34, y + 3, on ? accent() : muted());
        hit(x, y, 30 + font.width(on ? "вкл" : "выкл") + 6, 14, toggle);
    }

    /**
     * ◀ value ▶ with the unit after the number. Clicking the number lets you type it. {@code step} gets the current
     * value and returns the step size; Shift multiplies it by ten.
     */
    void stepper(String id, int x, int y, int w, int value, int min, int max, IntUnaryOperator step, String unit, IntConsumer set) {
        boolean editing = focusId.equals(id);
        int bw = 16;
        if (theme.night()) well(x, y, w, 15, editing);
        else panel(x, y, w, 15, line(), field(), field2());
        boolean canDown = value > min, canUp = value < max;
        int shift = shiftHeld ? 10 : 1;
        button(x, y, bw, 15, "◀", false, canDown, () -> set.accept(Math.max(min, value - step.applyAsInt(value) * shift)));
        button(x + w - bw, y, bw, 15, "▶", false, canUp, () -> set.accept(Math.min(max, value + step.applyAsInt(value) * shift)));
        if (editing && selectAll && !buffer.isEmpty()) {
            int tw = font.width(buffer.toString());
            g.fill(x + w / 2 - tw / 2 - 2, y + 2, x + w / 2 + (tw + 1) / 2 + 2, y + 13, theme.night() ? 0x66FFC93C : selected());
        }
        String shown = editing ? buffer + (selectAll || caretBlink / 20 % 2 != 0 ? "" : "_")
            : value == 0 && zero != null ? zero : value + (unit.isEmpty() ? "" : " " + unit);
        zero = null;
        center(fit(shown, w - bw * 2 - 4), x + w / 2, y + 4, editing ? ink() : ink());
        int ix = x + bw, iw = w - bw * 2;
        hit(ix, y, iw, 15, () -> focus(id, Integer.toString(value), true, 6, text -> {
            try {
                set.accept(Math.clamp(Integer.parseInt(text.strip()), min, max));
            } catch (NumberFormatException ignored) {
                // keep the old value
            }
        }));
    }

    /** Free text field: names and search. */
    void textField(String id, int x, int y, int w, String value, String placeholder, int limit, Consumer<String> set) {
        boolean editing = focusId.equals(id);
        if (theme.night()) {
            well(x, y, w, 15, editing);
            if (over(x, y, w, 15)) g.requestCursor(com.mojang.blaze3d.platform.cursor.CursorTypes.IBEAM);
        } else panel(x, y, w, 15, editing ? accent() : line(), field(), field2());
        String shown = editing ? buffer.toString() : value;
        if (shown.isEmpty() && !editing) text(fit(placeholder, w - 8), x + 4, y + 4, muted());
        else {
            String cut = fit(shown, w - 12 - (editing ? 4 : 0));
            text(cut + (editing && caretBlink / 20 % 2 == 0 ? "_" : ""), x + 4, y + 4, ink());
        }
        hit(x, y, w, 15, () -> focus(id, value, false, limit, set));
    }

    // ---- typing ----
    boolean shiftHeld;
    /** Text shown instead of 0 by the next stepper (for example «как у ивента»). */
    String zero;

    void focus(String id, String value, boolean numericField, int limit, Consumer<String> done) {
        if (!focusId.isEmpty() && !focusId.equals(id)) commitFocus();
        focusId = id;
        buffer.setLength(0);
        buffer.append(value);
        numeric = numericField;
        selectAll = numericField;
        maxLength = limit;
        commit = done;
    }

    boolean focused() { return !focusId.isEmpty(); }

    void commitFocus() {
        if (focusId.isEmpty()) return;
        var done = commit;
        String text = buffer.toString();
        focusId = "";
        commit = null;
        if (done != null) done.accept(text);
    }

    void cancelFocus() {
        focusId = "";
        commit = null;
    }

    /** Text fields write through on every key, so the value is never lost to Ctrl+S, autosave or closing. */
    private void live() {
        if (!numeric && commit != null) commit.accept(buffer.toString());
    }

    boolean typed(int codePoint) {
        if (focusId.isEmpty()) return false;
        if (codePoint < 32 || codePoint == 127) return true;
        if (numeric && (codePoint < '0' || codePoint > '9')) return true;
        if (selectAll) {
            buffer.setLength(0);
            selectAll = false;
        }
        if (buffer.length() >= maxLength) return true;
        buffer.appendCodePoint(codePoint);
        live();
        return true;
    }

    boolean backspace() {
        if (focusId.isEmpty()) return false;
        if (selectAll) {
            buffer.setLength(0);
            selectAll = false;
        } else if (!buffer.isEmpty()) buffer.setLength(buffer.offsetByCodePoints(buffer.length(), -1));
        live();
        return true;
    }

    /** True while something is being typed and the field was committed (Enter). */
    boolean enter() {
        if (focusId.isEmpty()) return false;
        commitFocus();
        return true;
    }

    // ---- shared list pieces (used by every section with a scrolling list) ----

    /** Registers a scroll area and draws its bar; returns the clamped first visible row. */
    int scrollList(int x, int y, int w, int h, int total, int rowH, int current, IntConsumer set) {
        int rows = h / rowH;
        int offset = Math.clamp(current, 0, Math.max(0, total - rows));
        final int[] now = {offset};
        var scroller = new Scroller(x, y, w, h, total, rows, () -> now[0], v -> { now[0] = v; set.accept(v); });
        scrollers.add(scroller);
        if (total > rows) {
            int barH = scroller.barH();
            int barY = y + (h - barH) * offset / Math.max(1, scroller.max());
            if (theme.night()) { // black track, gold thumb, like the journal lists
                g.fill(x + w + 1, y, x + w + 6, y + h, NightShell.BLACK);
                g.fill(x + w + 2, y + 1, x + w + 5, y + h - 1, NightShell.NIGHT_BG);
                g.fill(x + w + 2, barY + 1, x + w + 5, barY + barH - 1, NightShell.GOLD);
            } else {
                g.fill(x + w + 1, y, x + w + 6, y + h, line());
                g.fill(x + w + 1, barY, x + w + 6, barY + barH, accent());
            }
        }
        return offset;
    }

    /** The scroller the keys act on: the last one while a picker is open, else the first list. */
    private Scroller activeScroller(boolean top) {
        if (scrollers.isEmpty()) return null;
        return top ? scrollers.getLast() : scrollers.getFirst();
    }

    private void dragTo(Scroller s, double y) {
        int free = s.h() - s.barH();
        if (free <= 0 || s.max() == 0) return;
        int pos = (int) Math.round((y - s.y() - s.barH() / 2.0) / free * s.max());
        s.set().accept(Math.clamp(pos, 0, s.max()));
    }

    /** Mouse down on a scroll bar track starts a drag. */
    boolean grab(double x, double y, boolean topOnly) {
        for (int i = scrollers.size() - 1; i >= 0; i--) {
            var s = scrollers.get(i);
            if (topOnly && i != scrollers.size() - 1) break;
            if (s.max() > 0 && x >= s.x() + s.w() && x < s.x() + s.w() + 8 && y >= s.y() && y < s.y() + s.h()) {
                dragging = s;
                dragTo(s, y);
                return true;
            }
        }
        return false;
    }

    boolean drag(double y) {
        if (dragging == null) return false;
        dragTo(dragging, y);
        return true;
    }

    void release() { dragging = null; }

    boolean wheel(double x, double y, double vertical, boolean topOnly) {
        for (int i = scrollers.size() - 1; i >= 0; i--) {
            var s = scrollers.get(i);
            if (topOnly && i != scrollers.size() - 1) break;
            if (x >= s.x() && x < s.x() + s.w() + 8 && y >= s.y() && y < s.y() + s.h()) {
                s.set().accept(Math.clamp(s.get().getAsInt() + (vertical > 0 ? -1 : 1), 0, s.max()));
                return true;
            }
        }
        return false;
    }

    boolean scrollKey(int key, boolean topOnly) {
        var s = activeScroller(topOnly);
        if (s == null || s.max() == 0) return false;
        int now = s.get().getAsInt();
        int next = switch (key) {
            case InputConstants.KEY_UP -> now - 1;
            case InputConstants.KEY_DOWN -> now + 1;
            case InputConstants.KEY_PAGEUP -> now - s.rows();
            case InputConstants.KEY_PAGEDOWN -> now + s.rows();
            case InputConstants.KEY_HOME -> 0;
            case InputConstants.KEY_END -> s.max();
            default -> now;
        };
        if (next == now && key != InputConstants.KEY_UP && key != InputConstants.KEY_DOWN) return false;
        s.set().accept(Math.clamp(next, 0, s.max()));
        return true;
    }

    void checkbox(int x, int y, boolean on, Runnable toggle) {
        if (theme.night()) {
            boolean hover = over(x - 2, y - 2, 16, 16);
            g.fill(x, y, x + 12, y + 12, NightShell.BLACK);
            g.fill(x + 2, y + 2, x + 10, y + 10, on ? NightShell.GOLD : hover ? NightShell.HOVER : NightShell.NIGHT_BG);
            if (on) { // pixel check mark in the dark ink on gold
                g.fill(x + 3, y + 6, x + 4, y + 8, NightShell.ON_GOLD);
                g.fill(x + 4, y + 7, x + 5, y + 9, NightShell.ON_GOLD);
                for (int i = 0; i < 4; i++) g.fill(x + 5 + i, y + 7 - i, x + 6 + i, y + 9 - i, NightShell.ON_GOLD);
            }
            if (hover) g.requestCursor(com.mojang.blaze3d.platform.cursor.CursorTypes.POINTING_HAND);
            hit(x - 2, y - 2, 16, 16, toggle);
            return;
        }
        panel(x, y, 12, 12, on ? activeBorder() : line(), on ? action() : field(), on ? actionDark() : card2());
        if (on) text("✓", x + 3, y + 2, onAction());
        hit(x - 2, y - 2, 16, 16, toggle);
    }

    boolean matches(String name, String search) {
        return search.isEmpty() || name.toLowerCase(Locale.ROOT).contains(search.toLowerCase(Locale.ROOT));
    }

    /** One list row frame: selected tint, hover, dimmed underline when off. */
    void rowFrame(int x, int y, int w, int h, boolean selected, boolean off, Runnable select) {
        boolean hover = over(x, y, w, h);
        if (theme.night()) { // raised card, hover lighter, gold ring on the selected row
            NightKit.tile(g, x, y, w, h, selected, hover && !selected, false);
            if (off) g.fill(x + 2, y + 2, x + w - 2, y + h - 2, 0x44000000);
            hit(x, y, w, h, select);
            return;
        }
        panel(x, y, w, h, selected ? accent() : line(), selected ? selected() : card(), selected ? selected() : card2());
        if (off) g.fill(x + 1, y + h - 2, x + w - 1, y + h - 1, line());
        hit(x, y, w, h, select);
    }

    String shown(String value, boolean changed) { return changed ? "● " + value : value; }
}
