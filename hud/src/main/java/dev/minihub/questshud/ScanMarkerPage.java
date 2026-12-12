package dev.minihub.questshud;

import com.mojang.blaze3d.platform.InputConstants;
import dev.minihub.questwire.ScanPoints;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/** Journal settings sub-tab "Точки": coordinates the team bought this match, one column, two when more than 8 points. */
final class ScanMarkerPage implements SettingsHooks.Page {
    static final String ID = "scan_points";
    private static final int ROWS = 8;
    private static final int ROW_H = 26;
    private static final int GAP = 8;
    private static final int HIDE_W = 56;
    private static final int DELETE_W = 52;
    private int x, y, w;

    /** One wide column until it overflows, then two. */
    private int columns() { return ScanMarkerHud.points().size() > ROWS ? 2 : 1; }
    private int columnWidth() { return columns() == 1 ? w : (w - GAP) / 2; }
    private int rowX(int index) { return x + (index / ROWS) * (columnWidth() + GAP); }
    private int rowY(int index) { return y + (index % ROWS) * ROW_H; }

    @Override
    public void extract(GuiGraphicsExtractor g, SettingsHooks.Look look, int x, int y, int w, int h,
            int mouseX, int mouseY, float tick) {
        this.x = x;
        this.y = y;
        this.w = w;
        var font = look.font();
        var points = ScanMarkerHud.points();
        if (points.isEmpty()) {
            g.text(font, "Пока пусто.", x + 4, y + 6, look.ink(), false);
            g.text(font, "Купи «Разведку» в магазине матча: точка появится у тебя и у всей команды.", x + 4, y + 20, look.muted(), false);
            g.text(font, "Список очищается, когда начинается новый матч Бинго.", x + 4, y + 34, look.muted(), false);
            return;
        }
        var client = Minecraft.getInstance();
        int col = columnWidth();
        for (int i = 0; i < Math.min(points.size(), ROWS * 2); i++) {
            var point = points.get(i);
            boolean hidden = ScanMarkerHud.hidden(point);
            int rx = rowX(i);
            int ry = rowY(i);
            g.fill(rx, ry, rx + col, ry + ROW_H - 2, look.line());
            g.fill(rx + 1, ry + 1, rx + col - 1, ry + ROW_H - 3, hidden ? look.paper() : look.card());
            int icon = ROW_H - 6;
            if (!JournalArt.drawTarget(g, point.offer(), point.target(), rx + 2, ry + 2, icon, hidden ? 0x70FFFFFF : 0xFFFFFFFF)) {
                g.fill(rx + 2, ry + 2, rx + 2 + icon, ry + 2 + icon, 0xFF3E5A4C);
            }
            int textX = rx + icon + 6;
            int textW = col - icon - 8 - HIDE_W - DELETE_W - 6;
            String coords = point.x() + " " + (point.hasY() ? String.valueOf(point.y()) : "~") + " " + point.z();
            String where = switch (point.dimension().getPath()) {
                case "the_nether" -> "Незер";
                case "the_end" -> "Край";
                default -> "";
            };
            if (client.player != null && client.level != null && point.dimension().equals(client.level.dimension().identifier())) {
                where = Math.round(Math.hypot(point.x() + .5 - client.player.getX(), point.z() + .5 - client.player.getZ())) + " бл.";
            }
            String second = coords + (where.isEmpty() ? "" : " · " + where) + " · " + point.buyer();
            g.text(font, font.plainSubstrByWidth(point.title(), textW), textX, ry + 3, hidden ? look.muted() : look.ink(), false);
            g.text(font, font.plainSubstrByWidth(second, textW), textX, ry + 13, look.muted(), false);
            int bx = rx + col - DELETE_W - HIDE_W - 5;
            look.button(g, bx, ry + 4, HIDE_W, 16, hidden ? "Показать" : "Скрыть", false, mouseX, mouseY);
            look.button(g, bx + HIDE_W + 2, ry + 4, DELETE_W, 16, "Удалить", false, mouseX, mouseY);
        }
        g.text(font, BingoDraw.fit(font, "Скрыть видишь только ты, удалить увидит вся команда. Новый матч очищает список", col * 2 + 4),
            x + 2, y + ROWS * ROW_H + 2, look.muted(), false);
    }

    @Override
    public boolean click(double mx, double my, int button) {
        if (button != InputConstants.MOUSE_BUTTON_LEFT) return false;
        var points = ScanMarkerHud.points();
        int col = columnWidth();
        for (int i = 0; i < Math.min(points.size(), ROWS * 2); i++) {
            int bx = rowX(i) + col - DELETE_W - HIDE_W - 5;
            int by = rowY(i) + 4;
            if (my < by || my >= by + 16) continue;
            if (mx >= bx && mx < bx + HIDE_W) {
                ScanMarkerHud.toggle(points.get(i));
                return true;
            }
            if (mx >= bx + HIDE_W + 2 && mx < bx + HIDE_W + 2 + DELETE_W) {
                ScanMarkerHud.remove(points.get(i));
                return true;
            }
        }
        return false;
    }
}
