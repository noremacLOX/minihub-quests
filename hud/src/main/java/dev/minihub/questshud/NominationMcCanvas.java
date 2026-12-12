package dev.minihub.questshud;

import java.util.UUID;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;

/** NominationCanvas over the real GUI graphics, for the panels of task D. */
final class NominationMcCanvas implements NominationCanvas {
    private final GuiGraphicsExtractor g;
    private final ItogiView view;

    NominationMcCanvas(GuiGraphicsExtractor g, ItogiView view) { this.g = g; this.view = view; }

    private static int opaque(int c) { return (c >>> 24) == 0 ? c | 0xFF000000 : c; }

    @Override public int width(String text) { return view.font().width(text); }
    @Override public void fill(int x1, int y1, int x2, int y2, int argb) { g.fill(x1, y1, x2, y2, opaque(argb)); }
    @Override public void text(String text, int x, int y, int argb) { g.text(view.font(), text, x, y, opaque(argb), false); }
    @Override public void head(UUID player, int x, int y, int size) { view.head(g, player, x, y, size); }
    @Override public void icon(String itemId, int x, int y) {
        try {
            g.fakeItem(new ItemStack(BuiltInRegistries.ITEM.getValue(Identifier.parse(ObjectiveLabels.icon(itemId)))), x, y);
        } catch (RuntimeException ignored) {
        }
    }
    @Override public String itemName(String itemId) {
        try {
            return ObjectiveLabels.name(itemId);
        } catch (RuntimeException e) {
            return itemId;
        }
    }
    @Override public String entityName(String id) {
        try {
            return BuiltInRegistries.ENTITY_TYPE.getValue(Identifier.parse(id)).getDescription().getString();
        } catch (RuntimeException e) {
            return id;
        }
    }
    @Override public void clip(int x1, int y1, int x2, int y2) { g.enableScissor(x1, y1, x2, y2); }
    @Override public void unclip() { g.disableScissor(); }
    @Override public void tip(String text) { view.tooltip(text); }
    @Override public int ink() { return opaque(view.ink()); }
    @Override public int muted() { return opaque(view.muted()); }
    @Override public int accent() { return opaque(view.accent()); }
    @Override public int card() { return opaque(view.card()); }
    @Override public int line() { return opaque(view.line()); }
    @Override public int paper() { return opaque(view.paper()); }

    /**
     * Night theme: boxes get the night pages' 2 px black ring with the inset bevel (NightKit.card), card fills become
     * RAISE, a border other than the theme line stays as a 2 px ring. Small boxes and other themes keep the 1 px frame.
     */
    @Override public void frame(int x, int y, int w, int h, int fill, int border) {
        if (view.theme() == null || !view.theme().night() || w < 8 || h < 8) {
            NominationCanvas.super.frame(x, y, w, h, fill, border);
            return;
        }
        int f = opaque(fill);
        NightKit.card(g, x, y, w, h, f == card() ? NightShell.RAISE : f);
        int b = opaque(border);
        if (b != line() && b != NightShell.BLACK) NightKit.ring(g, x, y, w, h, 2, b);
    }
}
