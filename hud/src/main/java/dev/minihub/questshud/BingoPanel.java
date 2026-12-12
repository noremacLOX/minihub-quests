package dev.minihub.questshud;

import net.minecraft.client.gui.GuiGraphicsExtractor;

/** Marker for panels fed by the live Bingo state: ItogiScreen shows them even when no finished match is loaded. */
interface BingoPanel extends ItogiPanel {
    /** Standard text when the Bingo bridge is unavailable. */
    static void unavailable(GuiGraphicsExtractor g, ItogiView view, int x, int y, int w, int h) {
        String text = "Данные Бинго недоступны";
        g.text(view.font(), text, x + (w - view.font().width(text)) / 2, y + h / 2 - 4, view.muted(), false);
    }
}
