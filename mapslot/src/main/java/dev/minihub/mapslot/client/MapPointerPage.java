package dev.minihub.mapslot.client;

import dev.minihub.questshud.SettingsHooks;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.KeyEvent;

/**
 * Journal settings page for the map pointer (only loaded when MiniHub Quests HUD is installed).
 * Controls on the left; on the right a miniature of the whole screen (hotbar outline, crosshair) with the
 * sample card at its proportional place. Dragging the card in the miniature moves the real pointer.
 * Everything stays inside the page body; coordinates are journal window units.
 */
final class MapPointerPage implements SettingsHooks.Page {
    private static final int BH = 18;
    private static final int GAP = 4;
    private static final int LEFT_W = 250;
    private final MapPointerOptions options = MapPointerOptions.get();
    private boolean dragging;
    private boolean sliding;
    private double grabX;
    private double grabY;
    private int x, y;
    private int toggleW = 19;

    // Miniature screen: origin, size, scale (mini units per screen unit), and the screen it stands for.
    private int miniX, miniY, miniW, miniH, screenW = 1, screenH = 1;
    private float k = 1;
    private MapPointer.Box sample;

    private int sliderY() { return y + 26; }
    private int linesY() { return y + 48; }
    private int alignX() { return x + 130; }
    private int presetsY() { return y + 84; }
    private int nudgeY() { return y + 134; }
    private int nudgeX(int i) { return x + 40 + i * 24; }
    private int third() { return (LEFT_W - 2 * GAP) / 3; }
    private int resetX() { return x + LEFT_W - 70; }

    @Override
    public void extract(GuiGraphicsExtractor g, SettingsHooks.Look look, int x, int y, int w, int h, int mouseX, int mouseY, float tick) {
        this.x = x;
        this.y = y;
        var font = look.font();
        g.text(font, "Карточка с направлением к цели карты", x, y, look.ink(), false);

        double v = options.size / (double) (MapPointerOptions.SIZES.length - 1);
        look.slider(g, x, sliderY(), LEFT_W, "Размер", v, Math.round(options.scale() * 100) + "%", mouseX, mouseY);
        look.toggle(g, x, linesY(), "Две строки", options.twoLines, mouseX, mouseY);
        toggleW = 19 + font.width("Две строки");
        look.button(g, alignX(), linesY() - 3, LEFT_W - 130, BH, "Текст: " + options.align.label, true, mouseX, mouseY);

        g.text(font, "Положение", x, presetsY() - 11, look.ink(), false);
        var presets = MapPointerOptions.Preset.values();
        for (int i = 0; i < presets.length; i++) {
            look.button(g, presetX(i), presetY(i), third(), BH, presets[i].label, true, mouseX, mouseY);
        }

        g.text(font, "Точно:", x, nudgeY() + 5, look.ink(), false);
        String[] arrows = {"\u2190", "\u2191", "\u2193", "\u2192"};
        for (int i = 0; i < 4; i++) look.button(g, nudgeX(i), nudgeY(), 20, BH, arrows[i], true, mouseX, mouseY);
        look.button(g, resetX(), nudgeY(), 70, BH, "Сбросить", true, mouseX, mouseY);
        g.text(font, "Стрелки двигают на 1, с Shift на 10", x, nudgeY() + 26, look.muted(), false);

        drawMiniature(g, look, x + LEFT_W + 16, y, w - LEFT_W - 16, h, mouseX, mouseY);
    }

    private int presetX(int i) { return x + (i % 3) * (third() + GAP); }
    private int presetY(int i) { return presetsY() + (i / 3) * (BH + GAP); }

    private void drawMiniature(GuiGraphicsExtractor g, SettingsHooks.Look look, int left, int top, int width, int height,
            int mouseX, int mouseY) {
        var window = Minecraft.getInstance().getWindow();
        screenW = Math.max(1, window.getGuiScaledWidth());
        screenH = Math.max(1, window.getGuiScaledHeight());
        miniW = width;
        miniH = Math.round(width * screenH / (float) screenW);
        if (miniH > height - 14) {
            miniH = height - 14;
            miniW = Math.round(miniH * screenW / (float) screenH);
        }
        miniX = left + (width - miniW) / 2;
        miniY = top;
        k = miniW / (float) screenW;

        g.fill(miniX - 1, miniY - 1, miniX + miniW + 1, miniY + miniH + 1, look.line());
        g.fill(miniX, miniY, miniX + miniW, miniY + miniH / 2, 0xFF6F95C2);
        g.fill(miniX, miniY + miniH / 2, miniX + miniW, miniY + miniH, 0xFF557E3E);
        // Crosshair.
        int cx = miniX + miniW / 2, cy = miniY + miniH / 2;
        g.fill(cx - 3, cy, cx + 4, cy + 1, 0xC0FFFFFF);
        g.fill(cx, cy - 3, cx + 1, cy + 4, 0xC0FFFFFF);
        // Hotbar outline (182 x 22 at the bottom centre), with slot dividers.
        int hw = Math.round(182 * k), hh = Math.max(3, Math.round(22 * k));
        int hx = cx - hw / 2, hy = miniY + miniH - hh;
        g.fill(hx, hy, hx + hw, hy + hh, 0x60000000);
        g.outline(hx, hy, hw, hh, 0xC0FFFFFF);
        for (int i = 1; i < 9; i++) {
            int sx = hx + Math.round(i * 20 * k);
            g.fill(sx, hy + 1, sx + 1, hy + hh - 1, 0x60FFFFFF);
        }

        g.pose().pushMatrix();
        g.pose().translate(miniX, miniY);
        g.pose().scale(k, k);
        var box = MapPointer.draw(g, look.font(), MapPointer.SAMPLE, options, screenW, screenH);
        g.pose().popMatrix();
        sample = new MapPointer.Box(miniX + Math.round(box.left() * k), miniY + Math.round(box.top() * k),
            miniX + Math.round(box.right() * k), miniY + Math.round(box.bottom() * k));
        if (dragging || sample.contains(mouseX, mouseY)) {
            g.outline(sample.left() - 1, sample.top() - 1, sample.width() + 2, sample.height() + 2, look.accent());
        }
        if (dragging) {
            g.fill(cx, miniY, cx + 1, miniY + miniH, 0x60FFD84A);
            g.fill(miniX, cy, miniX + miniW, cy + 1, 0x60FFD84A);
        }
        String caption = "Тяни карточку мышкой, прилипает к краям";
        g.text(look.font(), caption, left + (width - look.font().width(caption)) / 2, miniY + miniH + 4, look.muted(), false);
    }

    private static boolean in(double mx, double my, int bx, int by, int bw, int bh) {
        return mx >= bx && mx < bx + bw && my >= by && my < by + bh;
    }

    @Override
    public boolean click(double mx, double my, int button) {
        if (button != 0) return false;
        if (in(mx, my, x, sliderY(), LEFT_W, 13)) {
            sliding = true;
            slide(mx);
            return true;
        }
        if (in(mx, my, x, linesY(), toggleW, 13)) return change(() -> options.twoLines = !options.twoLines);
        if (in(mx, my, alignX(), linesY() - 3, LEFT_W - 130, BH)) return change(options::cycleAlign);
        var presets = MapPointerOptions.Preset.values();
        for (int i = 0; i < presets.length; i++) {
            var preset = presets[i];
            if (in(mx, my, presetX(i), presetY(i), third(), BH)) return change(() -> options.apply(preset));
        }
        int[][] steps = {{-1, 0}, {0, -1}, {0, 1}, {1, 0}};
        for (int i = 0; i < 4; i++) {
            int[] step = steps[i];
            if (in(mx, my, nudgeX(i), nudgeY(), 20, BH)) return nudge(step[0], step[1]);
        }
        if (in(mx, my, resetX(), nudgeY(), 70, BH)) return change(options::reset);
        if (sample != null && sample.contains(mx, my)) {
            dragging = true;
            grabX = (mx - miniX) / k - options.left(screenW, Math.round(sample.width() / k));
            grabY = (my - miniY) / k - options.top(screenH, Math.round(sample.height() / k));
            return true;
        }
        return false;
    }

    private void slide(double mx) {
        int max = MapPointerOptions.SIZES.length - 1;
        int next = (int) Math.round(Math.clamp((mx - x) / (double) LEFT_W, 0, 1) * max);
        if (next != options.size) {
            options.size = next;
            options.percent = 0;
            options.save();
        }
    }

    @Override
    public boolean drag(double mx, double my, double dx, double dy) {
        if (sliding) {
            slide(mx);
            return true;
        }
        if (!dragging || sample == null) return false;
        int width = Math.round(sample.width() / k), height = Math.round(sample.height() / k);
        options.dragTo((int) Math.round((mx - miniX) / k - grabX), (int) Math.round((my - miniY) / k - grabY),
            width, height, screenW, screenH);
        return true;
    }

    @Override
    public boolean release(double mx, double my) {
        if (!dragging && !sliding) return false;
        dragging = false;
        sliding = false;
        options.save();
        return true;
    }

    @Override
    public boolean key(KeyEvent e) {
        if (e.isLeft()) return nudge(-1, 0);
        if (e.isRight()) return nudge(1, 0);
        if (e.isUp()) return nudge(0, -1);
        if (e.isDown()) return nudge(0, 1);
        return false;
    }

    private boolean nudge(int dx, int dy) {
        int step = Minecraft.getInstance().hasShiftDown() ? 10 : 1;
        return change(() -> options.nudge(dx * step, dy * step));
    }

    private boolean change(Runnable action) {
        action.run();
        options.save();
        return true;
    }

    @Override
    public void closed() {
        dragging = false;
        sliding = false;
        options.save();
    }
}
