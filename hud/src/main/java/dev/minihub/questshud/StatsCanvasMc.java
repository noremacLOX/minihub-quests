package dev.minihub.questshud;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;

/** Wraps the real GUI graphics as an {@link StatsCanvas} (task C). */
final class StatsCanvasMc {
    private StatsCanvasMc() {}

    static StatsCanvas of(GuiGraphicsExtractor g, Font font) {
        boolean night = WindowArt.night();
        return new StatsCanvas() {
            @Override public void fill(int x0, int y0, int x1, int y1, int argb) { g.fill(x0, y0, x1, y1, argb); }

            @Override public void text(String text, int x, int y, int argb, float size) {
                if (size == 1f) { g.text(font, text, x, y, argb, false); return; }
                g.pose().pushMatrix();
                g.pose().translate(x, y).scale(size);
                g.text(font, text, 0, 0, argb, false);
                g.pose().popMatrix();
            }

            @Override public void item(String id, int x, int y, int size) {
                g.pose().pushMatrix();
                g.pose().translate(x, y).scale(size / 16f);
                try { g.fakeItem(new ItemStack(BuiltInRegistries.ITEM.getValue(Identifier.parse(ObjectiveLabels.icon(id)))), 0, 0); } catch (RuntimeException ignored) { }
                g.pose().popMatrix();
            }

            @Override public int width(String text, float size) { return Math.round(font.width(text) * size); }

            /**
             * Night theme: boxes get the night pages' 2 px black ring with the inset bevel (NightKit.card). A translucent
             * fill marks a selection and becomes a raised fill with a 2 px ring in the border colour; a border other than
             * the theme line is kept as a 2 px ring. Small boxes and other themes keep the 1 px border.
             */
            @Override public void box(int x, int y, int w, int h, int fillArgb, int borderArgb) {
                if (!night || w < 8 || h < 8) {
                    StatsCanvas.super.box(x, y, w, h, fillArgb, borderArgb);
                    return;
                }
                boolean selection = fillArgb >>> 24 != 0xFF;
                NightKit.card(g, x, y, w, h, selection ? NightShell.RAISE : fillArgb);
                int border = borderArgb | 0xFF000000;
                if (border != NightShell.LINE && border != NightShell.BLACK) NightKit.ring(g, x, y, w, h, 2, border);
            }
        };
    }
}
