package dev.minihub.questshud;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/**
 * Journal settings page "Бинго": window takeover toggle and shortcuts to Bingo's own placement editor and config screen
 * (only with the Bingo mod; with our own engine the card is placed on the "Экран" page).
 */
final class BingoSettingsPage implements SettingsHooks.Page {
    private static final int ROW = 22;
    private int px, py, pw;

    @Override
    public void extract(GuiGraphicsExtractor g, SettingsHooks.Look look, int x, int y, int w, int h, int mouseX, int mouseY, float tick) {
        px = x; py = y; pw = w;
        int cx = x + 8;
        int cy = y + 8;
        look.toggle(g, cx, cy, "По K открывать окно MiniHub (карточка, команды, лента, очки)", BingoHub.option(), mouseX, mouseY);
        cy += ROW;
        boolean ok = BingoBridge.healthy();
        boolean own = BingoBridge.engine();
        if (!own && BingoBridge.modLoaded()) {
            look.button(g, cx, cy, 150, 16, "Положение карточки", false, mouseX, mouseY);
            look.button(g, cx + 156, cy, 150, 16, "Все настройки Бинго", false, mouseX, mouseY);
        }
        cy += ROW;
        String note = own ? "Бинго MiniHub: карточка и счёт настраиваются на странице «Экран»."
            : !BingoBridge.modLoaded() ? "Бинго MiniHub включается на сервере: тогда окно открывается клавишей B."
            : ok ? "Бинго подключено. Остальные настройки Бинго остаются в его собственном окне."
            : "Связь с Бинго недоступна: по K откроется родной экран Бинго. " + BingoBridge.lastError();
        g.text(look.font(), look.font().plainSubstrByWidth(note, w - 16), cx, cy, look.muted(), false);
    }

    @Override
    public boolean click(double mx, double my, int button) {
        if (button != InputConstants.MOUSE_BUTTON_LEFT) return false;
        int cx = px + 8, cy = py + 8;
        var mc = Minecraft.getInstance();
        if (mx >= cx && mx < px + pw - 8 && my >= cy && my < cy + 14) {
            BingoHub.setOption(!BingoHub.option());
            return true;
        }
        cy += ROW;
        if (!BingoBridge.thirdParty()) return false;
        if (my >= cy && my < cy + 16) {
            if (mx >= cx && mx < cx + 150) {
                var screen = BingoBridge.placementScreen(mc.gui.screen());
                if (screen != null) mc.gui.setScreen(screen);
                return true;
            }
            if (mx >= cx + 156 && mx < cx + 306) {
                var screen = BingoBridge.configScreen(mc.gui.screen());
                if (screen != null) mc.gui.setScreen(screen);
                return true;
            }
        }
        return false;
    }
}
