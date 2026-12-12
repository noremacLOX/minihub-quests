package dev.minihub.questshud;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;

/**
 * One tab of the post-match screen. Contract file: do not change without the round lead.
 * The screen (task B) owns the frame, title, coin box and the pull-out tabs under the window;
 * a panel draws only inside its rectangle (x, y, w, h) in GUI coordinates.
 */
public interface ItogiPanel {
    /** Emoji shown on the pull-out tab and the Russian name shown under the active tab. */
    String icon();
    String title();

    void extract(GuiGraphicsExtractor g, ItogiView view, int x, int y, int w, int h, int mouseX, int mouseY, float tick);

    default boolean click(ItogiView view, double mouseX, double mouseY, int button) { return false; }
    default boolean scroll(ItogiView view, double mouseX, double mouseY, double amount) { return false; }
    default boolean drag(ItogiView view, double mouseX, double mouseY, double dx, double dy) { return false; }
    default boolean release(ItogiView view, double mouseX, double mouseY) { return false; }
    default boolean key(ItogiView view, KeyEvent event) { return false; }
    /** Typed character (for search boxes). */
    default boolean chars(ItogiView view, CharacterEvent event) { return false; }
    /** Called when the tab becomes active or the shown match changes. */
    default void reset(ItogiView view) {}
}
