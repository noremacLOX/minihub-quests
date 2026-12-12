package dev.minihub.mapslot.client;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/**
 * Settings for the map pointer. Drag the sample card (it sticks to edges and the middle),
 * nudge it by a pixel with the arrow buttons or keys (Shift = 10), pick a corner, size, one or two lines, alignment.
 * Opened by /mapslot or from the MiniHub settings.
 */
public final class MapPointerScreen extends Screen {
    private static final int PANEL_W = 264;
    private final Screen parent;
    private final MapPointerOptions options = MapPointerOptions.get();
    private final List<Button> widgets = new ArrayList<>();
    private MapPointer.Box sample;
    private boolean dragging;
    private double grabX;
    private double grabY;
    private Button smaller;
    private Button larger;
    private Button lines;
    private Button align;

    public MapPointerScreen(Screen parent) {
        super(Component.literal("Указатель карты"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        widgets.clear();
        int x = width / 2 - PANEL_W / 2;
        int y = Math.max(28, height / 2 - 92);
        smaller = add("−", x, y, 20, b -> change(() -> options.resize(-1)));
        larger = add("+", x + PANEL_W - 20, y, 20, b -> change(() -> options.resize(1)));
        y += 24;
        lines = add("", x, y, 130, b -> change(() -> options.twoLines = !options.twoLines));
        align = add("", x + 134, y, 130, b -> change(options::cycleAlign));
        y += 28;
        var presets = MapPointerOptions.Preset.values();
        for (int i = 0; i < presets.length; i++) {
            var preset = presets[i];
            add(preset.label, x + (i % 3) * 89, y + (i / 3) * 22, 86, b -> change(() -> options.apply(preset)));
        }
        y += 50;
        add("←", x + 64, y, 30, b -> nudge(-1, 0));
        add("↑", x + 98, y, 30, b -> nudge(0, -1));
        add("↓", x + 132, y, 30, b -> nudge(0, 1));
        add("→", x + 166, y, 30, b -> nudge(1, 0));
        y += 30;
        add("Сбросить", x, y, 130, b -> change(options::reset));
        add("Готово", x + 134, y, 130, b -> onClose());
        refresh();
    }

    private Button add(String label, int x, int y, int w, Button.OnPress press) {
        var button = addRenderableWidget(Button.builder(Component.literal(label), press).bounds(x, y, w, 20).build());
        widgets.add(button);
        return button;
    }

    private void change(Runnable action) {
        action.run();
        options.save();
        refresh();
    }

    private void nudge(int dx, int dy) {
        int step = minecraft.hasShiftDown() ? 10 : 1;
        change(() -> options.nudge(dx * step, dy * step));
    }

    private void refresh() {
        smaller.active = options.canResize(-1);
        larger.active = options.canResize(1);
        lines.setMessage(Component.literal(options.twoLines ? "Две строки" : "Одна строка"));
        align.setMessage(Component.literal("Текст: " + options.align.label));
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float tick) {
        super.extractRenderState(g, mouseX, mouseY, tick);
        int cx = width / 2;
        int y = Math.max(28, height / 2 - 92);
        g.text(font, title, cx - font.width(title) / 2, y - 24, 0xFFFFFFFF, true);
        String hint = "Тяни образец мышкой. Стрелки сдвигают на 1, с Shift на 10";
        g.text(font, hint, cx - font.width(hint) / 2, y - 12, 0xFFB0B0B0, true);
        String size = "Размер: " + Math.round(options.scale() * 100) + "%";
        g.text(font, size, cx - font.width(size) / 2, y + 6, 0xFFFFFFFF, true);
        String nudge = "Точно:";
        g.text(font, nudge, cx - PANEL_W / 2, y + 108, 0xFFFFFFFF, true);
        sample = MapPointer.draw(g, font, MapPointer.SAMPLE, options);
        if (dragging || sample.contains(mouseX, mouseY)) {
            g.outline(sample.left() - 1, sample.top() - 1, sample.width() + 2, sample.height() + 2, 0xFFFFD84A);
        }
        if (dragging) {
            // Guides: the middle lines the card snaps to.
            g.fill(width / 2, 0, width / 2 + 1, height, 0x40FFD84A);
            g.fill(0, height / 2, width, height / 2 + 1, 0x40FFD84A);
        }
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        boolean onButton = widgets.stream().anyMatch(w -> w.isMouseOver(event.x(), event.y()));
        if (!onButton && event.button() == 0 && sample != null && sample.contains(event.x(), event.y())) {
            dragging = true;
            grabX = event.x() - sample.left();
            grabY = event.y() - sample.top();
            return true;
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        if (!dragging || sample == null) return super.mouseDragged(event, dx, dy);
        options.dragTo((int) Math.round(event.x() - grabX), (int) Math.round(event.y() - grabY),
            sample.width(), sample.height(), width, height);
        return true;
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (dragging) {
            dragging = false;
            options.save();
            return true;
        }
        return super.mouseReleased(event);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (event.isLeft()) nudge(-1, 0);
        else if (event.isRight()) nudge(1, 0);
        else if (event.isUp()) nudge(0, -1);
        else if (event.isDown()) nudge(0, 1);
        else return super.keyPressed(event);
        return true;
    }

    @Override
    public void onClose() {
        options.save();
        minecraft.gui.setScreen(parent);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
