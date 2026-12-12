package dev.minihub.questshud;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;

/**
 * Lets other mods extend the journal settings: extra buttons on the Метки tab ({@link #register}) and whole pages
 * shown as extra settings sub-tabs ({@link #registerPage}).
 */
public final class SettingsHooks {
    private SettingsHooks() {}

    public record Entry(String label, Consumer<Screen> open) {}

    private static final List<Entry> ENTRIES = new ArrayList<>();

    public static synchronized void register(String label, Consumer<Screen> open) {
        ENTRIES.add(new Entry(label, open));
    }

    public static synchronized List<Entry> entries() {
        return Collections.unmodifiableList(new ArrayList<>(ENTRIES));
    }

    /** Theme-aware drawing helpers handed to a {@link Page}; implemented by the journal with its current theme. */
    public interface Look {
        Font font();
        int ink();
        int muted();
        int accent();
        int card();
        int line();
        int paper();
        void button(GuiGraphicsExtractor g, int x, int y, int w, int h, String label, boolean active, int mouseX, int mouseY);
        void slider(GuiGraphicsExtractor g, int x, int y, int w, String label, double value01, String valueText,
            int mouseX, int mouseY);
        void toggle(GuiGraphicsExtractor g, int x, int y, String label, boolean on, int mouseX, int mouseY);
    }

    /** A settings page drawn inside the journal settings body (x, y, w, h in journal window units). */
    public interface Page {
        void extract(GuiGraphicsExtractor g, Look look, int x, int y, int w, int h, int mouseX, int mouseY, float tick);
        default boolean click(double mx, double my, int button) { return false; }
        default boolean drag(double mx, double my, double dx, double dy) { return false; }
        default boolean release(double mx, double my) { return false; }
        default boolean scroll(double mx, double my, double amount) { return false; }
        default boolean key(KeyEvent e) { return false; }
        default void closed() {}
    }

    public record PageEntry(String id, String label, String iconKey, Page page) {}

    private static final List<PageEntry> PAGES = new ArrayList<>();

    public static synchronized void registerPage(String id, String label, String iconKey, Page page) {
        PAGES.removeIf(entry -> entry.id().equals(id));
        PAGES.add(new PageEntry(id, label, iconKey, page));
    }

    public static synchronized List<PageEntry> pages() {
        return Collections.unmodifiableList(new ArrayList<>(PAGES));
    }
}
