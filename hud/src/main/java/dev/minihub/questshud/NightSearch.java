package dev.minihub.questshud;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.cursor.CursorTypes;
import java.util.Locale;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;

/** One search field per page. Coordinates are always in the shell's local space. */
final class NightSearch {
    static final int WIDTH = 137;
    private static final int Y = 8, H = 19;
    private final Runnable changed;
    private String placeholder = "Поиск · Ctrl+F";

    void placeholder(String value) { placeholder = value; }
    private String text = "";
    private boolean focused;
    private int left;

    NightSearch(Runnable changed) { this.changed = changed; }

    void reset() { focused = false; set(""); }
    boolean empty() { return text.isEmpty(); }
    String value() { return text; }
    void focus() { focused = true; }

    private static String normalize(String s) {
        return s.toLowerCase(Locale.ROOT).replace('ё', 'е');
    }

    boolean matches(String label) {
        return empty() || normalize(label).contains(normalize(text.strip()));
    }

    private void set(String s) {
        if (text.equals(s)) return;
        text = s;
        changed.run();
    }

    private boolean inside(double x, double y) {
        return x >= left && x < left + WIDTH && y >= Y && y < Y + H;
    }

    void draw(GuiGraphicsExtractor g, Font f, int right, double mx, double my) {
        left = right - WIDTH;
        boolean hover = inside(mx, my);
        NightKit.well(g, left, Y, WIDTH, H, focused || hover);
        if (hover) g.requestCursor(CursorTypes.POINTING_HAND);
        String shown = text + (focused ? "_" : "");
        while (f.width(shown) > WIDTH - 28) shown = shown.substring(shown.offsetByCodePoints(0, 1));
        g.text(f, shown.isEmpty() ? NightKit.fit(f, placeholder, WIDTH - 12) : shown, left + 6, Y + 6,
            shown.isEmpty() ? NightShell.MUTED : NightShell.INK, false);
        if (!empty()) g.text(f, "×", right - 13, Y + 6, hover && mx >= right - H ? NightShell.GOLD : NightShell.MUTED, false);
    }

    boolean click(double x, double y) {
        focused = inside(x, y);
        if (focused && x >= left + WIDTH - H && !empty()) set("");
        return focused;
    }

    boolean key(KeyEvent event) {
        int key = event.key();
        if (event.hasControlDown() && key == InputConstants.KEY_F) {
            focused = true;
            return true;
        }
        if (!focused) return false;
        switch (key) {
            case InputConstants.KEY_ESCAPE -> reset();
            case InputConstants.KEY_RETURN, InputConstants.KEY_NUMPADENTER, InputConstants.KEY_TAB -> focused = false;
            case InputConstants.KEY_BACKSPACE -> {
                if (!empty()) set(event.hasControlDown() ? "" : text.substring(0, text.offsetByCodePoints(text.length(), -1)));
            }
        }
        // Minecraft delivers the character separately. Consume menu keys and rail digits first.
        return true;
    }

    boolean chars(CharacterEvent event) {
        if (!focused) return false;
        int cp = event.codepoint();
        if (text.length() < 40 && !Character.isISOControl(cp) && cp != '§' && !(empty() && Character.isWhitespace(cp)))
            set(text + Character.toString(cp));
        return true;
    }
}
