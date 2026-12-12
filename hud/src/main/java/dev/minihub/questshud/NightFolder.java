package dev.minihub.questshud;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.cursor.CursorTypes;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.KeyEvent;

/** A small, keyboard-accessible folder anchored to a rail row. */
final class NightFolder {
    record Option(String id, String icon, String label) {}
    private static final int WIDTH = 154, ROW = 21, PAD = 4;
    private List<Option> options = List.of();
    private Consumer<String> choose;
    private String parent = "";
    private int x, y, selected = -1;
    private NightShell.Box anchor;

    static boolean isFolder(String id) { return NightSections.COLLECTION.equals(id) || NightSections.SETTINGS.equals(id) || "settings".equals(id); }

    static List<Option> settings() {
        var items = new ArrayList<Option>();
        items.add(new Option("window", "window", "Окно"));
        items.add(new Option("effects", "effects", "Эффекты"));
        items.add(new Option("markers", "markers", "Метки"));
        for (var page : SettingsHooks.pages()) {
            if (!page.id().equals("mapslot")) items.add(new Option("page:" + page.id(), page.iconKey(), page.label()));
        }
        return items;
    }

    static List<Option> persona(NightSections.Page page, NightSections.Host host) {
        return page.subs(host).stream().map(s -> new Option(s.id(), s.icon(), s.label())).toList();
    }

    boolean open() { return !options.isEmpty(); }
    String parent() { return parent; }
    void close() { options = List.of(); choose = null; parent = ""; }

    boolean show(String id, int h, List<NightShell.Item> rail, List<Option> choices, Consumer<String> action) {
        if (choices.isEmpty()) return false;
        for (int i = 0; i < rail.size(); i++) {
            if (!rail.get(i).id().equals(id)) continue;
            anchor = NightShell.itemBox(h, rail, i);
            x = Math.max(3, anchor.x() + anchor.w() + 5);
            y = Math.max(36, Math.min(anchor.y(), h - 4 - (choices.size() * ROW + 2 * PAD)));
            parent = id;
            options = List.copyOf(choices);
            choose = action;
            selected = -1;
            return true;
        }
        return false;
    }

    void draw(GuiGraphicsExtractor g, Font f, double mx, double my) {
        if (!open()) return;
        g.nextStratum();
        int h = options.size() * ROW + 2 * PAD;
        g.fill(x + 2, y + 3, x + WIDTH + 3, y + h + 4, 0x80000000);
        g.fill(x, y, x + WIDTH, y + h, NightShell.BLACK);
        g.fill(x + 2, y + 2, x + WIDTH - 2, y + h - 2, NightShell.NIGHT_BG);
        for (int i = 0; i < options.size(); i++) {
            var o = options.get(i);
            int top = y + PAD + i * ROW;
            boolean hover = NightAfterPages.over(mx, my, x + PAD, top, WIDTH - 2 * PAD, ROW);
            boolean on = hover || i == selected;
            if (on) g.fill(x + PAD, top, x + WIDTH - PAD, top + ROW, NightShell.HOVER);
            if (!PullTabs.iconSized(g, o.icon(), x + 9, top + 4, 13))
                PullTabs.icon(g, PullTabs.hasIcon(o.icon()) ? o.icon() : "settings", x + 11, top + 6, 1);
            NightKit.cut(g, f, o.label(), x + 28, top + 7, WIDTH - 36, on ? NightShell.INK : NightShell.MUTED);
            if (hover) g.requestCursor(CursorTypes.POINTING_HAND);
        }
    }

    boolean click(double mx, double my, int button) {
        if (!open()) return false;
        if (button == InputConstants.MOUSE_BUTTON_LEFT) {
            int index = (int) Math.floor((my - y - PAD) / ROW);
            if (mx >= x + PAD && mx < x + WIDTH - PAD && index >= 0 && index < options.size()) {
                select(index);
                return true;
            }
        }
        boolean allowOtherRailItem = NightFolder.isFolder(parent) && mx < 0 && !anchor.contains(mx, my);
        close();
        return !allowOtherRailItem;
    }

    boolean key(KeyEvent event) {
        if (!open()) return false;
        switch (event.key()) {
            case InputConstants.KEY_ESCAPE, InputConstants.KEY_LEFT -> close();
            case InputConstants.KEY_DOWN -> selected = (selected + 1) % options.size();
            case InputConstants.KEY_UP -> selected = selected < 0 ? options.size() - 1 : Math.floorMod(selected - 1, options.size());
            case InputConstants.KEY_RETURN, InputConstants.KEY_NUMPADENTER, InputConstants.KEY_RIGHT -> select(Math.max(0, selected));
            default -> { }
        }
        return true;
    }

    private void select(int index) {
        var action = choose;
        String id = options.get(index).id();
        close();
        action.accept(id);
    }
}
