package dev.minihub.questshud;

import com.mojang.blaze3d.platform.InputConstants;
import dev.minihub.questwire.PersonaWire;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/**
 * Settings page "Персона": the list of titles (left, scrollable), the selected title and the nick colour (right).
 * Body 544 x 229: list 250 wide at x+0, details 280 wide at x+264; the list is 215 high, the hint line sits in the last 14.
 */
final class PersonaPage implements SettingsHooks.Page {
    static final String ID = "persona";
    private static final int LIST_W = 250, ROW_H = 18, CAP_H = 12, GAP = 14, HINT_H = 14;
    private static final int WEAR_W = 80, AUTO_W = 46, SWATCH = 16, SWATCH_STEP = 20;
    private static final int BAR_Y = 62, BTN_Y = 74, PREVIEW_Y = 96, CAPTION_Y = 114, SWATCH_Y = 126, INFO_Y = 146;
    /** Gold readable on both parchment and dark journal themes. */
    private static final int GOLD_LIGHT = 0xFFC48A1E;

    /** Equipped / progress colour: the brass of the light themes, the prototype gold in the night theme. */
    private static int gold() { return WindowArt.night() ? 0xFFFFC93C : GOLD_LIGHT; }

    private record Line(PersonaWire.TitleRow row, String caption, int y) {}

    private int x, y, w, h, scroll, contentH;
    private String selected = "", hoverColor;
    private String focusColor;
    private long lastDraw;

    private int listH() { return h - HINT_H; }
    /** Button height: 18 like the night pages, 16 in the other themes. */
    private static int btnH() { return WindowArt.night() ? 18 : 16; }
    private int rx() { return x + LIST_W + GAP; }
    private int rw() { return w - LIST_W - GAP; }

    /** Captions and rows with y relative to the list top, scroll not applied. */
    private List<Line> lines(PersonaWire.State s) {
        var out = new ArrayList<Line>();
        int py = 0;
        for (int pass = 0; pass < 2; pass++) {
            boolean permanent = pass == 1, started = false;
            for (var row : s.titles()) {
                if (row.permanent() != permanent) continue;
                if (!started) { out.add(new Line(null, permanent ? "Навсегда" : "Переходящие", py)); py += CAP_H; started = true; }
                out.add(new Line(row, null, py));
                py += ROW_H;
            }
        }
        contentH = py;
        return out;
    }

    private PersonaWire.TitleRow selectedRow(PersonaWire.State s) {
        for (var row : s.titles()) if (row.id().equals(selected)) return row;
        return s.titles().isEmpty() ? null : s.titles().get(0);
    }

    private static String fmt(PersonaWire.TitleRow row, long value) {
        return row.distance() ? StatsFormat.distance(value) : StatsFormat.grouped(value);
    }

    private static String rowState(PersonaWire.State s, PersonaWire.TitleRow row) {
        if (row.id().equals(s.title())) return "надет";
        if (row.mine()) return "твой";
        if (row.permanent()) return StatsFormat.grouped(row.myValue()) + " из " + StatsFormat.grouped(row.goal());
        return row.holderName().isEmpty() ? "свободен" : "у " + row.holderName();
    }


    private static int colorRgb(PersonaWire.State s, String id, int fallback) {
        for (var c : s.colors()) if (c.id().equals(id)) return 0xFF000000 | c.rgb();
        return fallback;
    }

    @Override
    public void extract(GuiGraphicsExtractor g, SettingsHooks.Look look, int x, int y, int w, int h, int mouseX, int mouseY, float tick) {
        this.x = x; this.y = y; this.w = w; this.h = h;
        var font = look.font();
        long now = System.nanoTime();
        if (now - lastDraw > 400_000_000L) PersonaClient.request();
        lastDraw = now;
        var s = PersonaClient.state();
        if (s == null) {
            g.text(font, PersonaClient.supported() ? "Загрузка..." : "Нужен обновлённый сервер MiniHub Quests", x + 4, y + 6, look.muted(), false);
            return;
        }
        var lines = lines(s);
        scroll = Math.clamp(scroll, 0, Math.max(0, contentH - listH()));
        var current = selectedRow(s);
        if (current != null) selected = current.id();

        boolean night = WindowArt.night();
        // left column: the list
        int rowW = LIST_W - 6;
        g.enableScissor(x, y, x + LIST_W, y + listH());
        for (var line : lines) {
            int ry = y + line.y() - scroll;
            if (ry + (line.row() == null ? CAP_H : ROW_H) <= y || ry >= y + listH()) continue;
            if (line.row() == null) {
                if (night) {
                    NightShell.heading(g, font, line.caption(), x + 2, ry + 2, NightShell.MUTED);
                    continue;
                }
                g.text(font, line.caption(), x + 2, ry + 2, look.muted(), false);
                g.fill(x + 2 + font.width(line.caption()) + 4, ry + 6, x + rowW, ry + 7, look.line());
                continue;
            }
            var row = line.row();
            boolean sel = row == current, worn = row.id().equals(s.title());
            boolean hover = mouseX >= x && mouseX < x + rowW && mouseY >= Math.max(ry, y) && mouseY < Math.min(ry + ROW_H - 2, y + listH());
            if (night) NightKit.tile(g, x, ry, rowW, ROW_H - 2, sel, hover, false);
            else {
                g.fill(x, ry, x + rowW, ry + ROW_H - 2, sel ? look.card() : hover ? look.paper() : 0x00000000);
                if (sel) BingoDraw.border(g, x, ry, rowW, ROW_H - 2, 1, gold());
            }
            String st = BingoDraw.fit(font, rowState(s, row), 110);
            int stW = font.width(st);
            g.text(font, st, x + rowW - 5 - stW, ry + 5, worn ? gold() : row.mine() ? look.ink() : look.muted(), false);
            g.text(font, BingoDraw.fit(font, row.name(), rowW - 14 - stW), x + 5, ry + 5, look.ink(), false);
        }
        g.disableScissor();
        if (night) NightKit.scrollbar(g, x + LIST_W - 3, y, y + listH(), scroll, contentH);
        else if (contentH > listH()) {
            int barH = Math.max(12, listH() * listH() / contentH);
            int barY = y + (listH() - barH) * scroll / Math.max(1, contentH - listH());
            g.fill(x + LIST_W - 3, barY, x + LIST_W, barY + barH, look.line());
        }

        // right column: the selected title
        int rx = rx(), rw = rw();
        if (current != null) {
            g.text(font, "[" + current.name() + "]", rx, y, gold(), false);
            var rule = BingoDraw.fit(font, current.rule(), rw);
            g.text(font, rule, rx, y + 12, look.muted(), false);
            String a, b = null;
            if (current.permanent()) a = StatsFormat.grouped(current.myValue()) + " из " + StatsFormat.grouped(current.goal());
            else {
                a = current.holderName().isEmpty() ? "Пока никто не занял" : "Сейчас у " + current.holderName() + ": " + fmt(current, current.holderValue());
                b = current.mine() ? "Ты первый: " + fmt(current, current.myValue()) : "У тебя: " + fmt(current, current.myValue());
            }
            g.text(font, BingoDraw.fit(font, a, rw), rx, y + 28, look.ink(), false);
            if (b != null) g.text(font, BingoDraw.fit(font, b, rw), rx, y + 40, look.ink(), false);
            double ratio = current.permanent() ? current.goal() > 0 ? current.myValue() / (double) current.goal() : 0
                : current.holderValue() > 0 ? current.myValue() / (double) current.holderValue() : 0;
            ratio = Math.clamp(ratio, 0, 1);
            if (night) NightKit.bar(g, rx, y + BAR_Y, rw, 8, ratio, NightShell.GOLD);
            else {
                g.fill(rx, y + BAR_Y, rx + rw, y + BAR_Y + 6, look.line());
                g.fill(rx + 1, y + BAR_Y + 1, rx + rw - 1, y + BAR_Y + 5, look.paper());
                g.fill(rx + 1, y + BAR_Y + 1, rx + 1 + (int) Math.round((rw - 2) * ratio), y + BAR_Y + 5, gold());
            }

            boolean worn = current.id().equals(s.title());
            int bh = btnH();
            look.button(g, rx, y + BTN_Y, WEAR_W, bh, worn ? "Снять" : "Надеть", worn, mouseX, mouseY);
            if (!current.mine()) {
                if (night) NightKit.dim(g, rx, y + BTN_Y, WEAR_W, bh);
                else g.fill(rx, y + BTN_Y, rx + WEAR_W, y + BTN_Y + bh, BingoDraw.withAlpha(look.paper(), 0xB0));
            }
            look.button(g, rx + WEAR_W + 4, y + BTN_Y, AUTO_W, bh, "Авто", s.auto(), mouseX, mouseY);

            var mc = Minecraft.getInstance();
            String own = mc.player != null ? mc.player.getName().getString() : "ты";
            String lead = "[" + current.name() + "] ";
            g.text(font, "Пример", rx, y + PREVIEW_Y, look.muted(), false);
            int px = rx + font.width("Пример") + 8;
            g.text(font, lead, px, y + PREVIEW_Y, gold(), false);
            g.text(font, BingoDraw.fit(font, own, rx + rw - px - font.width(lead)), px + font.width(lead), y + PREVIEW_Y,
                colorRgb(s, s.color(), look.ink()), false);
        }

        // nick colour
        g.text(font, "Цвет ника", rx, y + CAPTION_Y, look.ink(), false);
        int noteX = rx + font.width("Цвет ника") + 8;
        g.text(font, BingoDraw.fit(font, "в команде остаётся цвет команды", rx + rw - noteX), noteX, y + CAPTION_Y, look.muted(), false);
        hoverColor = null;
        int total = s.colors().size() + 1;
        for (int i = 0; i < total; i++) {
            String id = i == 0 ? "" : s.colors().get(i - 1).id();
            boolean unlocked = i == 0 || s.colors().get(i - 1).unlocked();
            int sx = rx + i * SWATCH_STEP, sy = y + SWATCH_Y;
            boolean hover = mouseX >= sx && mouseX < sx + SWATCH && mouseY >= sy && mouseY < sy + SWATCH;
            if (hover) hoverColor = id;
            boolean chosen = id.equals(s.color());
            if (night) { // 2 px black ring (gold when chosen, hover tint), palette ink for the default colour
                int rgbN = i == 0 ? NightShell.INK : 0xFF000000 | s.colors().get(i - 1).rgb();
                g.fill(sx, sy, sx + SWATCH, sy + SWATCH, NightShell.BLACK);
                g.fill(sx + 2, sy + 2, sx + SWATCH - 2, sy + SWATCH - 2, rgbN);
                if (i == 0) g.fill(sx + 4, sy + SWATCH / 2 - 1, sx + SWATCH - 4, sy + SWATCH / 2 + 1, NightShell.MUTED);
                if (!unlocked) NightKit.dim(g, sx + 2, sy + 2, SWATCH - 4, SWATCH - 4);
                if (chosen) NightKit.ring(g, sx, sy, SWATCH, SWATCH, 2, NightShell.GOLD);
                else if (hover) NightKit.ring(g, sx, sy, SWATCH, SWATCH, 2, NightShell.HOVER);
                if (hover) g.requestCursor(com.mojang.blaze3d.platform.cursor.CursorTypes.POINTING_HAND);
                continue;
            }
            int rgb = i == 0 ? 0xFFE8E8E8 : 0xFF000000 | s.colors().get(i - 1).rgb();
            g.fill(sx, sy, sx + SWATCH, sy + SWATCH, chosen ? look.ink() : look.line());
            g.fill(sx + (chosen ? 2 : 1), sy + (chosen ? 2 : 1), sx + SWATCH - (chosen ? 2 : 1), sy + SWATCH - (chosen ? 2 : 1), rgb);
            if (!unlocked) g.fill(sx + 1, sy + 1, sx + SWATCH - 1, sy + SWATCH - 1, BingoDraw.withAlpha(look.paper(), 0xB8));
            if (i == 0) g.fill(sx + 4, sy + SWATCH / 2 - 1, sx + SWATCH - 4, sy + SWATCH / 2 + 1, 0xFF808080);
        }
        String shown = hoverColor != null ? hoverColor : focusColor != null ? focusColor : s.color();
        String name = "Обычный", note = null;
        for (var c : s.colors()) if (c.id().equals(shown)) {
            name = c.name();
            if (!c.unlocked()) note = "Откроется за: " + c.unlock();
        }
        g.text(font, name, rx, y + INFO_Y, look.ink(), false);
        if (note != null) g.text(font, BingoDraw.fit(font, note, rw - font.width(name) - 10), rx + font.width(name) + 10, y + INFO_Y, look.muted(), false);

        String hint = s.myMatches() < s.minMatches()
            ? "Переходящие титулы выдаются после " + s.minMatches() + " матчей · у тебя " + s.myMatches()
            : "Эффект вокруг игрока выбирается на вкладке «Эффекты»";
        g.text(font, BingoDraw.fit(font, hint, w - 4), x + 2, y + h - 9, look.muted(), false);
    }

    @Override
    public boolean click(double mx, double my, int button) {
        if (button != InputConstants.MOUSE_BUTTON_LEFT) return false;
        var s = PersonaClient.state();
        if (s == null) return false;
        focusColor = null;
        if (mx >= x && mx < x + LIST_W && my >= y && my < y + listH()) {
            for (var line : lines(s)) {
                int ry = y + line.y() - scroll;
                if (line.row() != null && my >= ry && my < ry + ROW_H - 2 && mx < x + LIST_W - 6) selected = line.row().id();
            }
            return true;
        }
        int rx = rx();
        var current = selectedRow(s);
        if (current != null && my >= y + BTN_Y && my < y + BTN_Y + btnH()) {
            if (mx >= rx && mx < rx + WEAR_W) {
                if (current.mine()) PersonaClient.choose(current.id().equals(s.title()) ? "" : current.id(), PersonaWire.KEEP);
                return true;
            }
            if (mx >= rx + WEAR_W + 4 && mx < rx + WEAR_W + 4 + AUTO_W) { PersonaClient.choose(PersonaWire.AUTO, PersonaWire.KEEP); return true; }
        }
        if (my >= y + SWATCH_Y && my < y + SWATCH_Y + SWATCH) {
            int total = s.colors().size() + 1;
            for (int i = 0; i < total; i++) {
                int sx = rx + i * SWATCH_STEP;
                if (mx < sx || mx >= sx + SWATCH) continue;
                String id = i == 0 ? "" : s.colors().get(i - 1).id();
                focusColor = id;
                if (i == 0 || s.colors().get(i - 1).unlocked()) PersonaClient.choose(PersonaWire.KEEP, id);
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean scroll(double mx, double my, double amount) {
        if (mx < x || mx >= x + LIST_W || my < y || my >= y + listH()) return false;
        scroll = Math.clamp(scroll - (int) Math.signum(amount) * ROW_H * 2, 0, Math.max(0, contentH - listH()));
        return true;
    }

    @Override
    public void closed() { lastDraw = 0; focusColor = null; }
}
