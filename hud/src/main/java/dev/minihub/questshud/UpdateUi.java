package dev.minihub.questshud;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/** The «Обновление» row of the journal settings and its confirm modal, drawn with the admin toolkit. */
final class UpdateUi {
    private final AdminUi ui = new AdminUi();
    private boolean modal;

    boolean modalOpen() { return modal; }

    void closeModal() { modal = false; }

    /** Draws the row; {@code row} is its top y in journal coordinates. Also clears the hit areas of the frame. */
    void drawRow(GuiGraphicsExtractor g, Font font, MenuTheme theme, double mx, double my, int row) {
        ui.begin(g, font, theme, mx, my);
        ui.text("Обновление", 45, row + 6, 1.15f, ui.ink());
        var state = Updater.state();
        String now = Updater.installedVersion();
        String status;
        int color = ui.ink();
        String button = null;
        boolean enabled = true;
        switch (state) {
            case DISABLED -> { status = "Версия " + now + " · проверка выключена"; color = ui.muted(); }
            case CHECKING -> { status = "Версия " + now + " · проверяю…"; color = ui.muted(); }
            case UP_TO_DATE -> status = "Версия " + now + " · актуальная";
            case AVAILABLE -> { status = "Вышла " + Updater.newVersion(); button = "Обновить"; }
            case DOWNLOADING -> { status = "Скачиваю… " + Updater.percent() + "%"; button = "Обновить"; enabled = false; }
            case DONE_MANUAL -> { status = "Скачано, перезапусти игру вручную"; color = ui.accent(); }
            default -> { status = Updater.error(); color = ui.warn(); button = "Повторить"; }
        }
        ui.text(ui.fit(status, 232), 160, row + 6, color);
        boolean drive = state == Updater.State.ERROR && !Updater.mirror().isEmpty();
        if (drive) ui.button(460, row, 62, 20, "Google Диск", false, true, Updater::openMirror);
        if (button != null) {
            ui.button(396, row, drive ? 60 : 126, 20, button, true, enabled, () -> {
                if (Updater.state() == Updater.State.ERROR && Updater.newVersion().isEmpty()) Updater.check();
                else if (Updater.state() == Updater.State.ERROR) Updater.install();
                else modal = true;
            });
        }
    }

    /** Confirm modal, drawn above everything else (journal coordinates, window 568 x 324). */
    void drawModal(GuiGraphicsExtractor g, Font font, MenuTheme theme, double mx, double my) {
        if (!modal) return;
        ui.g = g;
        ui.font = font;
        ui.theme = theme;
        ui.mx = mx;
        ui.my = my;
        ui.hit(-50, -50, 700, 500, () -> { });
        g.fill(0, 0, 568, 324, 0xAA000000);
        int x = 110, y = 96, w = 348, h = 122;
        ui.box(x, y, w, h);
        ui.text("Обновление " + Updater.newVersion(), x + 14, y + 10, 1.2f, ui.ink());
        String text = "Будет скачано обновление " + Updater.newVersion() + ". "
            + (Updater.canRelaunch() ? "Игра закроется и сама запустится заново. "
                : "Игра закроется, запусти её снова сама. ")
            + "Если идёт матч, ты выйдешь с сервера.";
        ui.paragraph(text, x + 14, y + 30, w - 28, 5, ui.muted());
        ui.button(x + 14, y + 94, 190, 18, "Обновить и перезапустить", true, true, () -> {
            modal = false;
            Updater.install();
        });
        ui.button(x + 214, y + 94, 120, 18, "Отмена", false, true, () -> modal = false);
        if (!Updater.mirror().isEmpty()) {
            String alt = "Не скачивается? Google Диск";
            int aw = font.width(alt);
            ui.text(alt, x + w - 14 - aw, y + 10, ui.accent());
            ui.hit(x + w - 14 - aw, y + 8, aw, 11, () -> { modal = false; Updater.openMirror(); });
        }
    }

    boolean click(double x, double y) { return ui.click(x, y); }
}
