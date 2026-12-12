package dev.minihub.questshud;

import com.mojang.blaze3d.platform.cursor.CursorType;
import com.mojang.blaze3d.platform.cursor.CursorTypes;
import dev.minihub.questshud.JournalOptions.Align;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

/**
 * Настройки → Расположение: one editor for every HUD element, drag on a miniature of the game screen (like Bingo's own
 * placement screen). Elements: the Bingo card (Bingo's client config, or our own card HUD when the server runs our engine or the
 * Bingo mod is not installed), the event plate, the score, time and info panels (position,
 * size and on-off in JournalOptions) and the map pointer card of the mapslot module (read through reflection; absent when
 * the module is not installed). Two presets lay all of them out at once.
 * Drag the inside of an element to move it, drag its edge or corner to scale it (aspect ratio kept, 5 % steps). Clicking an
 * element (or its row) selects it: the right column then shows that window's own settings (Показывать, Размер, Текст ...).
 * The mock itself can be zoomed (mouse wheel, 100..400 %, or the controls in its corner) and panned by dragging empty space,
 * so small panels stay easy to see and grab on large monitors.
 */
final class PlacementPage implements SettingsHooks.Page {
    private enum Item {
        BINGO("Карточка Бинго", 0xFF3FA7B8, false), PLATE("Плашка ивента", 0xFFE0A030, true),
        SCORE("Счёт", 0xFFB388FF, true), TIME("Время", 0xFFFF7A90, true), INFO("Координаты", 0xFF4CC2FF, true),
        POINTER("Указатель карты", 0xFF8BD450, false);

        final String label;
        final int color;
        /** Has an on-off switch (and stays listed in the right column while switched off). */
        final boolean toggle;

        Item(String label, int color, boolean toggle) { this.label = label; this.color = color; this.toggle = toggle; }

        /** Marker colour; in the night theme the palette tones (the card keeps its teal so no two windows share one). */
        int tone(boolean night) {
            if (!night) return color;
            return switch (this) {
                case BINGO -> color;
                case PLATE -> NightShell.GOLD;
                case SCORE -> 0xFFB883FC;
                case TIME -> NightShell.ROSE;
                case INFO -> NightShell.SKY;
                case POINTER -> NightShell.MINT;
            };
        }
    }

    private static final String[] PRESETS = {"Стандарт", "Минимум"}, BUTTONS = {"Стандарт", "Минимум", "Моменты"};
    private static final int PRESET_H = 16;
    private static final int GOLD = 0xFFFFC93C, E_L = 1, E_R = 2, E_T = 4, E_B = 8;
    private static final int ZOOM_MIN = 100, ZOOM_MAX = 400, ZOOM_STEP = 25, ZOOM_H = 14;
    /** Snap distance in pixels of the mock (the same at any zoom), and the always visible centre guides (gold, ~35 % alpha). */
    private static final float SNAP_PX = 6f;
    private static final int GUIDE_DIM = 0x59FFC93C;
    private static final String MAGNET = "Магнит";

    /**
     * Diagonal resize cursors. 26.3 drives the mouse cursor through SDL3 (not GLFW): a type created here is requested every
     * frame through GuiGraphicsExtractor.requestCursor and the game resets it to the arrow on frames without a request.
     * SDL system cursor ids: 5 = NWSE resize, 6 = NESW resize; when the system has none the hand is used (never the move cross).
     */
    private static final class Diagonal {
        static final CursorType NWSE = CursorType.createStandardCursor(5, "resize_nwse", CursorTypes.POINTING_HAND);
        static final CursorType NESW = CursorType.createStandardCursor(6, "resize_nesw", CursorTypes.POINTING_HAND);

        private Diagonal() {}
    }

    /** A clickable region of the right column, collected while drawing. */
    private record Zone(int x, int y, int w, int h, Runnable action) {}

    /** What is under the mouse on the mock: an element and the edges grabbed (0 = inside, move). */
    private record Hit(Item item, int edges) {}

    /** A snap line in game GUI pixels; from / to (NaN = not set) bound its length for a line taken from another panel. */
    private record Target(float pos, float from, float to, boolean centre) {}

    private final JournalOptions options;
    /** The element whose own settings are shown; null = the list of all windows. */
    private Item selected;
    private Item dragging;
    private int dragEdges;
    private float[] dragStart;
    private int dragPercent, lastPercent;
    private double grabX, grabY;
    private Hit hover;
    private final List<Zone> zones = new ArrayList<>();
    // layout of the last frame (journal window units)
    private int miniX, miniY, miniW, miniH, screenW = 1, screenH = 1, colX, colW;
    private int normH = 26, gap = 6, presetY;
    private final int[] presetX = new int[3], presetW = new int[3];
    /** The right column shows the "Моменты на экране" toggles (opened by the button under the mock). */
    private boolean moments;
    private final List<Item> listed = new ArrayList<>();
    private float k = 1;
    // zoom of the mock: percent, and the top-left corner of the visible part in game GUI pixels
    private int zoomPct = ZOOM_MIN;
    private float viewX, viewY;
    /** Panning the view: left drag on empty mock space, or right / middle drag. */
    private boolean panning, panLeft;
    private double panTravel;
    private int ctrlX, ctrlY, ctrlW, ctrlH, magnetW;

    PlacementPage(JournalOptions options) { this.options = options; }

    static void register(JournalOptions options) {
        SettingsHooks.registerPage("placement", "Экран", "plate", new PlacementPage(options));
    }

    // ---- elements: screen rectangles {left, top, width, height} in game GUI pixels ----

    private MatchPanelsHud.Kind kind(Item item) {
        return item == Item.SCORE ? MatchPanelsHud.Kind.SCORE : item == Item.TIME ? MatchPanelsHud.Kind.TIME : MatchPanelsHud.Kind.INFO;
    }

    /** The card edited here is our own HUD panel (engine on the server, or no Bingo mod to draw one). */
    private static boolean ownCard() { return EngineCardHud.own(); }

    private boolean toggle(Item item) { return item.toggle || item == Item.BINGO && ownCard(); }

    private boolean enabled(Item item) {
        return switch (item) {
            case PLATE -> options.eventHudEnabled();
            case SCORE, TIME, INFO -> MatchPanelsHud.panel(options, kind(item)).enabled();
            case BINGO -> !ownCard() || options.cardHud().enabled();
            default -> true;
        };
    }

    private void setEnabled(Item item, boolean on) {
        if (item == Item.PLATE) options.setEventHudEnabled(on);
        else if (item == Item.BINGO) options.cardHud().setEnabled(on);
        else MatchPanelsHud.panel(options, kind(item)).setEnabled(on);
    }

    /** Size of a HUD item whether or not it is switched on. */
    private float[] hudSize(Item item) {
        var mc = Minecraft.getInstance();
        return item == Item.PLATE ? MatchEventHud.previewSize(mc, options) : MatchPanelsHud.previewSize(mc, options, kind(item));
    }

    private void setPosition(Item item, JournalOptions.HudPosition pos) {
        if (item == Item.PLATE) options.setEventHudPosition(pos);
        else MatchPanelsHud.panel(options, kind(item)).setPosition(pos);
    }

    /** Stored position of a box at (left, top): the exact inverse of HudPosition.left / top, so a centred box is stored as centred (0.5). */
    private JournalOptions.HudPosition toPos(float left, float top, float w, float h) {
        return JournalOptions.HudPosition.fromRect(screenW, screenH, left, top, w, h,
            MatchEventHud.edgeMargin(), MatchEventHud.topMargin(), MatchEventHud.edgeMargin());
    }

    private float[] rect(Item item) {
        switch (item) {
            case BINGO -> {
                if (ownCard()) {
                    if (!enabled(item)) return null;
                    float[] r = EngineCardHud.rect(Minecraft.getInstance(), options);
                    return new float[] {r[0], r[1], r[2], r[3]};
                }
                var p = BingoBridge.cardPlacement();
                if (p == null) return null;
                float w = BingoBridge.CARD_W * p.scale(), h = BingoBridge.CARD_H * p.scale();
                float left = p.right() ? screenW - w - p.offsetX() : p.offsetX();
                float top = p.bottom() ? screenH - h - p.offsetY() : p.offsetY();
                return new float[] {left, top, w, h};
            }
            case PLATE -> {
                if (!enabled(item)) return null;
                float[] size = hudSize(item);
                var pos = options.eventHudPosition();
                return new float[] {pos.left(screenW, size[0], MatchEventHud.edgeMargin()),
                    pos.top(screenH, size[1], MatchEventHud.topMargin(), MatchEventHud.edgeMargin()), size[0], size[1]};
            }
            case SCORE, TIME, INFO -> {
                if (!enabled(item)) return null;
                return MatchPanelsHud.rect(Minecraft.getInstance(), options, kind(item));
            }
            default -> {
                if (!MapSlotLink.available()) return null;
                return MapSlotLink.rect(screenW, screenH);
            }
        }
    }

    private void moveTo(Item item, float left, float top, float w, float h) {
        switch (item) {
            case BINGO -> {
                if (ownCard()) {
                    options.cardHud().setPosition(toPos(left, top, w, h));
                    return;
                }
                var p = BingoBridge.cardPlacement();
                if (p == null) return;
                boolean right = left + w / 2 > screenW / 2f, bottom = top + h / 2 > screenH / 2f;
                int ox = Math.max(0, Math.round(right ? screenW - w - left : left));
                int oy = Math.max(0, Math.round(bottom ? screenH - h - top : top));
                BingoBridge.setCardPlacement(new BingoBridge.CardPlacement(right, bottom, ox, oy, p.scale()), false);
            }
            case PLATE, SCORE, TIME, INFO -> setPosition(item, toPos(left, top, w, h));
            default -> MapSlotLink.dragTo(Math.round(left), Math.round(top), Math.round(w), Math.round(h), screenW, screenH);
        }
    }

    // ---- presets ----

    /** Стандарт: everything on; Минимум: no score and no info line. The card goes top-left, sizes stay as they are. */
    private void applyPreset(int index) {
        boolean minimal = index == 1;
        options.setEventHudEnabled(true);
        options.timeHud().setEnabled(true);
        options.scoreHud().setEnabled(!minimal);
        options.infoHud().setEnabled(!minimal);
        var card = BingoBridge.cardPlacement();
        if (ownCard()) {
            options.cardHud().set(true, new JournalOptions.HudPosition(0, 0));
        } else if (card != null) {
            BingoBridge.setCardPlacement(new BingoBridge.CardPlacement(false, false, MatchEventHud.edgeMargin(), MatchEventHud.topMargin(), card.scale()), true);
        }
        MatchPanelsHud.layoutStandard(Minecraft.getInstance(), options, true);
    }

    // ---- sizes and text alignment ----

    private int percent(Item item) {
        return switch (item) {
            case BINGO -> ownCard() ? options.cardHud().percent() : bingoPercent();
            case PLATE -> options.eventHudPercent();
            case SCORE, TIME, INFO -> MatchPanelsHud.panel(options, kind(item)).percent();
            default -> MapSlotLink.percent();
        };
    }

    private int bingoPercent() {
        var p = BingoBridge.cardPlacement();
        return p == null ? 100 : Math.round(p.scale() * 100 / 5f) * 5;
    }

    private int maxPercent(Item item) { return item == Item.BINGO && !ownCard() ? bingoMaxPercent() : JournalOptions.HUD_MAX_PERCENT; }

    /** 200 %, and never larger than the card still fitting the screen. */
    private int bingoMaxPercent() {
        int fit = (int) Math.floor(Math.min(screenW / (float) BingoBridge.CARD_W, screenH / (float) BingoBridge.CARD_H) * 20) * 5;
        return Math.max(50, Math.min(200, fit));
    }

    /** Sets the size (5 % steps); the pointer and the third-party card are saved when the drag ends. */
    private void setPercent(Item item, int next) {
        switch (item) {
            case BINGO -> {
                if (ownCard()) {
                    options.cardHud().setPercent(next);
                    return;
                }
                var p = BingoBridge.cardPlacement();
                if (p != null) BingoBridge.setCardPlacement(new BingoBridge.CardPlacement(p.right(), p.bottom(), p.offsetX(), p.offsetY(), next / 100f), false);
            }
            case PLATE -> options.setEventHudPercent(next);
            case SCORE, TIME, INFO -> MatchPanelsHud.panel(options, kind(item)).setPercent(next);
            default -> MapSlotLink.setPercent(next);
        }
    }

    /** Scales an element from the rectangle it had (r0 at p0 %) to p %, keeping the chosen corner where it was. */
    private void applyScale(Item item, float[] r0, int p0, int p, boolean anchorRight, boolean anchorBottom) {
        float nw = r0[2] * p / p0, nh = r0[3] * p / p0;
        setPercent(item, p);
        float left = anchorRight ? r0[0] + r0[2] - nw : r0[0], top = anchorBottom ? r0[1] + r0[3] - nh : r0[1];
        left = (float) Math.clamp(left, 0, Math.max(0, screenW - nw));
        top = (float) Math.clamp(top, 0, Math.max(0, screenH - nh));
        moveTo(item, left, top, nw, nh);
    }

    private void resetSize(Item item) {
        int p0 = percent(item);
        if (p0 == 100) return;
        float[] r0 = rect(item);
        if (r0 == null || item == Item.INFO && options.infoHud().position() == null) setPercent(item, 100);
        else applyScale(item, r0, p0, 100, false, false);
        saveExternal(item);
    }

    private void saveExternal(Item item) {
        if (item == Item.BINGO) {
            var p = ownCard() ? null : BingoBridge.cardPlacement();
            if (p != null) BingoBridge.setCardPlacement(p, true);
        } else if (item == Item.POINTER) MapSlotLink.save();
    }

    /** Elements with text inside have an alignment setting (the third-party Bingo card is drawn by its own mod). */
    private boolean hasAlign(Item item) { return item != Item.BINGO; }

    private String[] alignLabels(Item item) {
        return item == Item.POINTER ? new String[] {"Авто", "Слева", "Справа"}
            : new String[] {Align.LEFT.label, Align.CENTER.label, Align.RIGHT.label};
    }

    private int alignIndex(Item item) {
        return switch (item) {
            case PLATE -> options.eventHudAlign().ordinal();
            case SCORE, TIME, INFO -> MatchPanelsHud.panel(options, kind(item)).align().ordinal();
            default -> switch (MapSlotLink.alignName()) {
                case "LEFT" -> 1;
                case "RIGHT" -> 2;
                default -> 0;
            };
        };
    }

    private void setAlign(Item item, int index) {
        switch (item) {
            case PLATE -> options.setEventHudAlign(Align.values()[index]);
            case SCORE, TIME, INFO -> MatchPanelsHud.panel(options, kind(item)).setAlign(Align.values()[index]);
            default -> MapSlotLink.setAlign(new String[] {"AUTO", "LEFT", "RIGHT"}[index]);
        }
    }

    // ---- drawing ----

    @Override
    public void extract(GuiGraphicsExtractor g, SettingsHooks.Look look, int x, int y, int w, int h, int mouseX, int mouseY, float tick) {
        var mc = Minecraft.getInstance();
        var font = look.font();
        screenW = Math.max(1, mc.getWindow().getGuiScaledWidth());
        screenH = Math.max(1, mc.getWindow().getGuiScaledHeight());
        MatchPanelsHud.firstLayout(mc, options);
        zones.clear();
        miniW = Math.min(330, w - 190);
        miniH = Math.round(miniW * screenH / (float) screenW);
        // leave a row under the miniature for the presets
        int maxH = h - 16 - 3 - PRESET_H - 3;
        if (miniH > maxH) { miniH = maxH; miniW = Math.round(miniH * screenW / (float) screenH); }
        miniX = x;
        miniY = y + 16;
        k = miniW / (float) screenW;
        colX = miniX + miniW + 14;
        colW = x + w - colX;
        clampView();
        // zoom controls and the hint share the row above the mock (outside it, so they never cover a panel)
        layoutControls(font);
        int room = (ctrlW > 0 ? ctrlX - 6 : x + w) - x;
        String hint = null;
        for (String candidate : new String[] {"Двигай окна, тяни за край или угол - размер. Колесо - приближение. Alt - без магнита",
            "Двигай окна на макете, тяни за край или угол - размер. Колесо мыши - приближение",
            "Двигай окна, тяни за край или угол. Колесо - приближение", "Колесо мыши - приближение"}) {
            if (font.width(candidate) <= room) { hint = candidate; break; }
        }
        if (hint != null) g.text(font, hint, x, y + (ZOOM_H - 8) / 2, look.ink(), false);
        hover = dragging != null || panning ? null : hit(mouseX, mouseY);
        float kz = zoomK();
        boolean night = options.theme().night();

        // the game screen mock: dark world, hotbar, crosshair (a picture of the game, not a themed surface), zoomed and clipped
        g.fill(miniX - 1, miniY - 1, miniX + miniW + 1, miniY + miniH + 1, night ? 0xFF000000 : look.line());
        g.enableScissor(miniX, miniY, miniX + miniW, miniY + miniH);
        g.fill(miniX, miniY, miniX + miniW, miniY + miniH, 0xFF20262E);
        g.fill(miniX, Math.round(sy(screenH * 2 / 3f)), miniX + miniW, miniY + miniH, 0xFF2B3A22);
        int hotL = Math.round(sx((screenW - 182) / 2f)), hotR = Math.round(sx((screenW + 182) / 2f));
        int hotB = Math.round(sy(screenH - 1)), hotT = Math.min(Math.round(sy(screenH - 23)), hotB - 3);
        g.fill(hotL, hotT, hotR, hotB, 0xFF474A52);
        int z = Math.max(1, zoomPct / 100), cx = Math.round(sx(screenW / 2f)), cy = Math.round(sy(screenH / 2f));
        g.fill(cx - 3 * z, cy, cx + 4 * z, cy + z, 0xFFB8B8B8);
        g.fill(cx, cy - 3 * z, cx + z, cy + 4 * z, 0xFFB8B8B8);

        drawCentreGuides(g);

        for (Item item : Item.values()) {
            float[] r = rect(item);
            if (r == null) continue;
            g.pose().pushMatrix();
            g.pose().translate(miniX, miniY).scale(kz).translate(-viewX, -viewY);
            switch (item) {
                case BINGO -> drawCardMock(g, r);
                case PLATE -> MatchEventHud.preview(g, mc, options, options.eventHudPosition());
                case SCORE, TIME, INFO -> MatchPanelsHud.preview(g, mc, options, kind(item));
                default -> MapSlotLink.drawSample(g, font, screenW, screenH);
            }
            g.pose().popMatrix();
            int c = item.tone(night);
            int x0 = Math.round(sx(r[0])), y0 = Math.round(sy(r[1]));
            int x1 = x0 + Math.max(2, Math.round(r[2] * kz)), y1 = y0 + Math.max(2, Math.round(r[3] * kz));
            boolean sel = item == selected;
            BingoDraw.border(g, x0 - 1, y0 - 1, x1 - x0 + 2, y1 - y0 + 2, sel ? 2 : 1, sel ? GOLD : (c & 0xFFFFFF) | 0x80000000);
            int edges = dragging == item ? dragEdges : hover != null && hover.item() == item ? hover.edges() : 0;
            if (edges != 0) edgeGlow(g, x0, y0, x1, y1, edges);
            if (sel) corners(g, x0, y0, x1, y1);
            if (dragging == item && dragEdges != 0 && y0 >= miniY + 9) {
                g.text(font, percent(item) + "%", x0, y0 - 9, GOLD, true);
            }
        }
        drawSnapGuides(g);
        g.disableScissor();
        drawZoomControls(g, look, mouseX, mouseY);

        // cursor: diagonal arrows on corners, straight arrows on edges, the move cross only for moving a window / the view
        Hit cursor = dragging != null ? new Hit(dragging, dragEdges) : hover;
        if (cursor != null) {
            int e = cursor.edges();
            boolean horizontal = (e & (E_L | E_R)) != 0, vertical = (e & (E_T | E_B)) != 0;
            CursorType type;
            if (horizontal && vertical) {
                boolean left = (e & E_L) != 0, top = (e & E_T) != 0;
                type = left == top ? Diagonal.NWSE : Diagonal.NESW; // top-left and bottom-right: NW-SE
            }
            else if (horizontal) type = CursorTypes.RESIZE_EW;
            else if (vertical) type = CursorTypes.RESIZE_NS;
            else type = CursorTypes.RESIZE_ALL;
            g.requestCursor(type);
        } else if (panning && zoomPct > ZOOM_MIN) g.requestCursor(CursorTypes.RESIZE_ALL);
        else if (overControls(mouseX, mouseY)) g.requestCursor(CursorTypes.POINTING_HAND);

        // presets under the miniature: buttons share its width in proportion to their labels
        presetY = miniY + miniH + 3;
        int sum = 0;
        for (String name : BUTTONS) sum += font.width(name) + 12;
        float stretch = (miniW - (BUTTONS.length - 1) * 4) / (float) sum;
        int px = miniX;
        for (int i = 0; i < BUTTONS.length; i++) {
            presetX[i] = px;
            presetW[i] = i == BUTTONS.length - 1 ? miniX + miniW - px : Math.round((font.width(BUTTONS[i]) + 12) * stretch);
            boolean momentsButton = i == PRESETS.length;
            look.button(g, presetX[i], presetY, presetW[i], PRESET_H, BUTTONS[i], momentsButton && moments, mouseX, mouseY);
            final int index = i;
            zones.add(new Zone(presetX[i], presetY, presetW[i], PRESET_H, () -> {
                if (momentsButton) {
                    moments = !moments;
                    selected = null;
                } else applyPreset(index);
            }));
            px += presetW[i] + 4;
        }

        listed.clear();
        for (Item item : Item.values()) if (toggle(item) || rect(item) != null) listed.add(item);
        if (selected != null && !listed.contains(selected)) selected = null;
        if (selected != null) moments = false;
        if (moments) drawMoments(g, look, mouseX, mouseY);
        else if (selected == null) drawList(g, look, h, mouseX, mouseY);
        else drawDetails(g, look, selected, h, mouseX, mouseY);
    }

    // ---- guides and magnet ----

    private static boolean altHeld() {
        return com.mojang.blaze3d.platform.InputConstants.isKeyDown(com.mojang.blaze3d.platform.InputConstants.KEY_LALT)
            || com.mojang.blaze3d.platform.InputConstants.isKeyDown(com.mojang.blaze3d.platform.InputConstants.KEY_RALT);
    }

    /** The magnet works while it is switched on and Alt is not held. */
    private boolean magnetActive() { return options.snapMagnet() && !altHeld(); }

    /** The pointer and a third-party card may sit right at the screen edge; the HUD panels stop at their margins. */
    private boolean reachesEdge(Item item) { return item == Item.POINTER || item == Item.BINGO && !ownCard(); }

    /** Snap lines of one axis (vertical = lines of constant x): screen centre first, then the screen edges / margins, then the other panels. */
    private List<Target> targets(Item self, boolean vertical) {
        float size = vertical ? screenW : screenH;
        int near = vertical ? MatchEventHud.edgeMargin() : MatchEventHud.topMargin(), far = MatchEventHud.edgeMargin();
        List<Target> list = new ArrayList<>();
        list.add(new Target(size / 2f, Float.NaN, Float.NaN, true));
        if (reachesEdge(self)) {
            list.add(new Target(0, Float.NaN, Float.NaN, false));
            list.add(new Target(size, Float.NaN, Float.NaN, false));
        }
        list.add(new Target(near, Float.NaN, Float.NaN, false));
        list.add(new Target(size - far, Float.NaN, Float.NaN, false));
        for (Item other : Item.values()) {
            if (other == self) continue;
            float[] r = rect(other);
            if (r == null) continue;
            float a = vertical ? r[0] : r[1], len = vertical ? r[2] : r[3];
            float from = vertical ? r[1] : r[0], to = from + (vertical ? r[3] : r[2]);
            list.add(new Target(a + len / 2f, from, to, false));
            list.add(new Target(a, from, to, false));
            list.add(new Target(a + len, from, to, false));
        }
        return list;
    }

    /** Moves the start of a box so that one of its lines (start + offsets) lands on the nearest target within the threshold. */
    private static float snapAxis(float start, float[] offsets, List<Target> targets, float threshold) {
        float best = threshold, result = start;
        for (Target t : targets) for (float o : offsets) {
            float d = Math.abs(start + o - t.pos());
            if (d < best) { best = d; result = t.pos() - o; }
        }
        return result;
    }

    /** Positions of the dragged box's lines on one axis: all three while moving, only the grabbed edges while scaling. */
    private float[] draggedLines(float[] r, boolean vertical) {
        float a = vertical ? r[0] : r[1], len = vertical ? r[2] : r[3];
        if (dragEdges == 0) return new float[] {a, a + len / 2f, a + len};
        int low = vertical ? E_L : E_T, high = vertical ? E_R : E_B;
        if ((dragEdges & low) != 0) return new float[] {a};
        if ((dragEdges & high) != 0) return new float[] {a + len};
        return new float[0];
    }

    /** The two centre lines: always drawn, thin and dim; full gold while a line of the dragged panel (centre or edge) lies on them. */
    private void drawCentreGuides(GuiGraphicsExtractor g) {
        boolean litV = false, litH = false;
        float[] r = dragging == null ? null : rect(dragging);
        if (r != null) {
            float eps = Math.max(0.02f, 0.75f / zoomK());
            for (float p : draggedLines(r, true)) litV |= Math.abs(p - screenW / 2f) <= eps;
            for (float p : draggedLines(r, false)) litH |= Math.abs(p - screenH / 2f) <= eps;
        }
        int x = Math.round(sx(screenW / 2f)), y = Math.round(sy(screenH / 2f));
        g.fill(x, miniY, x + 1, miniY + miniH, litV ? GOLD : GUIDE_DIM);
        g.fill(miniX, y, miniX + miniW, y + 1, litH ? GOLD : GUIDE_DIM);
    }

    /** Short gold lines for every active snap: the dragged panel's line on a screen margin or on a line of another panel. */
    private void drawSnapGuides(GuiGraphicsExtractor g) {
        if (dragging == null || !magnetActive()) return;
        float[] r = rect(dragging);
        if (r == null) return;
        float eps = Math.max(0.02f, 0.75f / zoomK()), pad = 6f;
        for (boolean vertical : new boolean[] {true, false}) {
            for (float p : draggedLines(r, vertical)) {
                for (Target t : targets(dragging, vertical)) {
                    if (t.centre() || Math.abs(p - t.pos()) > eps) continue;
                    float from = vertical ? r[1] : r[0], to = from + (vertical ? r[3] : r[2]);
                    if (!Float.isNaN(t.from())) { from = Math.min(from, t.from()); to = Math.max(to, t.to()); }
                    else { from -= pad; to += pad; }
                    if (vertical) {
                        int x = Math.round(sx(t.pos()));
                        g.fill(x, Math.round(sy(from)), x + 1, Math.round(sy(to)) + 1, GOLD);
                    } else {
                        int y = Math.round(sy(t.pos()));
                        g.fill(Math.round(sx(from)), y, Math.round(sx(to)) + 1, y + 1, GOLD);
                    }
                }
            }
        }
    }

    // ---- zoom of the mock ----

    /** Mock pixels per game GUI pixel at the current zoom. */
    private float zoomK() { return k * zoomPct / 100f; }

    /** Mock (journal window) x / y of a game GUI coordinate. */
    private float sx(float gx) { return miniX + (gx - viewX) * zoomK(); }

    private float sy(float gy) { return miniY + (gy - viewY) * zoomK(); }

    /** Game GUI coordinate under a mouse position. */
    private double gameX(double mx) { return viewX + (mx - miniX) / zoomK(); }

    private double gameY(double my) { return viewY + (my - miniY) / zoomK(); }

    /** Keeps the visible part inside the screen. */
    private void clampView() {
        float visW = screenW * 100f / zoomPct, visH = screenH * 100f / zoomPct;
        viewX = Math.clamp(viewX, 0f, Math.max(0f, screenW - visW));
        viewY = Math.clamp(viewY, 0f, Math.max(0f, screenH - visH));
    }

    /** Sets the zoom keeping the game point under the anchor (mock coordinates) where it is. */
    private void zoomTo(int pct, double ax, double ay) {
        pct = Math.clamp(pct, ZOOM_MIN, ZOOM_MAX);
        if (pct == zoomPct) return;
        double gx = gameX(ax), gy = gameY(ay);
        zoomPct = pct;
        viewX = (float) (gx - (ax - miniX) / zoomK());
        viewY = (float) (gy - (ay - miniY) / zoomK());
        clampView();
    }

    private void zoomCenter(int pct) { zoomTo(pct, miniX + miniW / 2.0, miniY + miniH / 2.0); }

    private void layoutControls(net.minecraft.client.gui.Font font) {
        magnetW = font.width(MAGNET) + 12;
        ctrlW = magnetW + 6 + 14 + 2 + font.width("400%") + 8 + 2 + 14 + 2 + font.width("1:1") + 10;
        ctrlH = ZOOM_H;
        if (ctrlW > miniW) { ctrlW = 0; return; }
        ctrlX = miniX + miniW - ctrlW;
        ctrlY = miniY - 2 - ctrlH;
    }

    private boolean overControls(double mx, double my) {
        return ctrlW > 0 && mx >= ctrlX && mx < ctrlX + ctrlW && my >= ctrlY && my < ctrlY + ctrlH;
    }

    /** "-  200%  +  1:1" in the row above the mock, right aligned; the buttons are click zones. */
    private void drawZoomControls(GuiGraphicsExtractor g, SettingsHooks.Look look, int mouseX, int mouseY) {
        if (ctrlW <= 0) return;
        var font = look.font();
        int bx = ctrlX;
        boolean magnet = options.snapMagnet();
        look.button(g, bx, ctrlY, magnetW, ZOOM_H, MAGNET, magnet, mouseX, mouseY);
        if (magnet && !night()) BingoDraw.border(g, bx, ctrlY, magnetW, ZOOM_H, 1, GOLD);
        zones.add(new Zone(bx, ctrlY, magnetW, ZOOM_H, () -> options.setSnapMagnet(!options.snapMagnet())));
        bx += magnetW + 6;
        look.button(g, bx, ctrlY, 14, ZOOM_H, "-", false, mouseX, mouseY);
        zones.add(new Zone(bx, ctrlY, 14, ZOOM_H, () -> zoomCenter(zoomPct - ZOOM_STEP)));
        bx += 14 + 2;
        int labelW = font.width("400%") + 8;
        String label = zoomPct + "%";
        g.text(font, label, bx + (labelW - font.width(label)) / 2, ctrlY + (ZOOM_H - 8) / 2 + 1, zoomPct == ZOOM_MIN ? look.ink() : GOLD, false);
        bx += labelW + 2;
        look.button(g, bx, ctrlY, 14, ZOOM_H, "+", false, mouseX, mouseY);
        zones.add(new Zone(bx, ctrlY, 14, ZOOM_H, () -> zoomCenter(zoomPct + ZOOM_STEP)));
        bx += 14 + 2;
        int resetW = ctrlX + ctrlW - bx;
        look.button(g, bx, ctrlY, resetW, ZOOM_H, "1:1", false, mouseX, mouseY);
        zones.add(new Zone(bx, ctrlY, resetW, ZOOM_H, () -> { zoomPct = ZOOM_MIN; viewX = viewY = 0; }));
    }

    /** Hover / grab feedback: the grabbed edges in gold, inside the frame. */
    private void edgeGlow(GuiGraphicsExtractor g, int x0, int y0, int x1, int y1, int edges) {
        int t = 2;
        if ((edges & E_L) != 0) g.fill(x0 - 1, y0 - 1, x0 - 1 + t, y1 + 1, GOLD);
        if ((edges & E_R) != 0) g.fill(x1 + 1 - t, y0 - 1, x1 + 1, y1 + 1, GOLD);
        if ((edges & E_T) != 0) g.fill(x0 - 1, y0 - 1, x1 + 1, y0 - 1 + t, GOLD);
        if ((edges & E_B) != 0) g.fill(x0 - 1, y1 + 1 - t, x1 + 1, y1 + 1, GOLD);
    }

    /** Small gold squares on the corners of the selected element: it can be scaled from there. */
    private void corners(GuiGraphicsExtractor g, int x0, int y0, int x1, int y1) {
        for (int cx : new int[] {x0 - 1, x1 + 1}) for (int cy : new int[] {y0 - 1, y1 + 1}) {
            g.fill(cx - 3, cy - 3, cx + 3, cy + 3, 0xFF000000);
            g.fill(cx - 2, cy - 2, cx + 2, cy + 2, GOLD);
        }
    }

    // ---- right column: the list of windows ----

    private void drawList(GuiGraphicsExtractor g, SettingsHooks.Look look, int h, int mouseX, int mouseY) {
        var font = look.font();
        fitColumn(h - 16);
        int by = miniY;
        for (Item item : listed) {
            int bh = blockH(item);
            boolean hot = hover != null && hover.item() == item || mouseX >= colX && mouseX < colX + colW && mouseY >= by && mouseY < by + bh;
            if (night()) {
                NightKit.tile(g, colX, by, colW, bh, item == selected, hot, false);
                g.fill(colX + 2, by + 2, colX + 5, by + bh - 2, item.tone(true));
            } else {
                g.fill(colX, by, colX + colW, by + bh, hot ? look.card() : look.paper());
                BingoDraw.border(g, colX, by, colW, bh, 1, hot ? GOLD : look.line());
                g.fill(colX + 1, by + 1, colX + 4, by + bh - 1, item.color);
            }
            final Item picked = item;
            zones.add(new Zone(colX, by, colW, bh, () -> selected = picked));
            String size = sizeText(item);
            int sizeW = font.width(size);
            g.text(font, size, colX + colW - 8 - sizeW, by + 7, look.muted(), false);
            if (toggle(item)) {
                look.toggle(g, colX + 8, by + 5, item.label, enabled(item), mouseX, mouseY);
                zones.add(new Zone(colX + 4, by + 2, 24 + font.width(item.label), 18, () -> setEnabled(picked, !enabled(picked))));
            } else {
                g.text(font, item.label, colX + 10, by + 7, look.ink(), false);
            }
            by += bh + gap;
        }
    }

    /** Row height and gap so every listed window fits into the page height (6 rows * 26 + 5 * 6 = 186 normally). */
    private void fitColumn(int available) {
        normH = 26;
        gap = 6;
        int count = listed.size();
        if (count == 0) return;
        if (columnHeight(count) > available) gap = 2;
        int excess = columnHeight(count) - available;
        if (excess > 0) normH = Math.max(20, normH - (excess + count - 1) / count);
    }

    private int columnHeight(int count) { return count * normH + (count - 1) * gap; }

    private int blockH(Item item) { return normH; }

    // ---- right column: "Моменты на экране" ----

    private void drawMoments(GuiGraphicsExtractor g, SettingsHooks.Look look, int mouseX, int mouseY) {
        var font = look.font();
        int by = miniY;
        header(g, look, by, GOLD);
        g.text(font, "Моменты на экране", colX + 10, by + 9, look.ink(), false);
        int backW = font.width("Все окна") + 12, backX = colX + colW - 5 - backW;
        look.button(g, backX, by + headBtnY(), backW, btnH(), "Все окна", false, mouseX, mouseY);
        zones.add(new Zone(backX, by + headBtnY(), backW, btnH(), () -> moments = false));
        by += 26 + 5;
        by = momentRow(g, look, by, "Клетка закрыта", options.momentCapture(), () -> options.setMomentCapture(!options.momentCapture()), mouseX, mouseY);
        by = momentRow(g, look, by, "Закрыли соперники", options.momentRival(), () -> options.setMomentRival(!options.momentRival()), mouseX, mouseY);
        by = momentRow(g, look, by, "Одна клетка до линии", options.momentNear(), () -> options.setMomentNear(!options.momentNear()), mouseX, mouseY);
        var lines = font.split(Component.literal("Всплывающие окошки сверху по центру, когда закрывают клетки или собирают линию."), colW - 8);
        for (int i = 0; i < Math.min(3, lines.size()); i++) g.text(font, lines.get(i), colX + 4, by + 2 + i * 10, look.muted(), false);
    }

    private int momentRow(GuiGraphicsExtractor g, SettingsHooks.Look look, int by, String label, boolean on, Runnable toggle, int mouseX, int mouseY) {
        block(g, look, by, 22);
        look.toggle(g, colX + 8, by + 4, label, on, mouseX, mouseY);
        zones.add(new Zone(colX + 4, by + 1, colW - 8, 20, toggle));
        return by + 22 + 5;
    }

    // ---- right column: one window's own settings ----

    private void drawDetails(GuiGraphicsExtractor g, SettingsHooks.Look look, Item item, int h, int mouseX, int mouseY) {
        var font = look.font();
        int by = miniY;
        // header: name and the way back to the list
        header(g, look, by, item.tone(night()));
        g.text(font, item.label, colX + 10, by + 9, look.ink(), false);
        int backW = font.width("Все окна") + 12, backX = colX + colW - 5 - backW;
        look.button(g, backX, by + headBtnY(), backW, btnH(), "Все окна", false, mouseX, mouseY);
        zones.add(new Zone(backX, by + headBtnY(), backW, btnH(), () -> selected = null));
        by += 26 + 5;

        if (toggle(item)) {
            by = block(g, look, by, 22);
            look.toggle(g, colX + 8, by + 4, "Показывать", enabled(item), mouseX, mouseY);
            zones.add(new Zone(colX + 4, by + 1, colW - 8, 20, () -> setEnabled(item, !enabled(item))));
            by += 22 + 5;
        }

        by = block(g, look, by, 22);
        int percent = percent(item);
        g.text(font, "Размер " + percent + "%", colX + 10, by + 7, look.ink(), false);
        int resetW = font.width("Сбросить") + 12, resetX = colX + colW - 5 - resetW;
        int resetY = by + (night() ? 2 : 3);
        look.button(g, resetX, resetY, resetW, btnH(), "Сбросить", false, mouseX, mouseY);
        zones.add(new Zone(resetX, resetY, resetW, btnH(), () -> resetSize(item)));
        by += 22 + 5;

        if (hasAlign(item)) {
            by = block(g, look, by, 40);
            g.text(font, "Текст", colX + 10, by + 5, look.muted(), false);
            String[] labels = alignLabels(item);
            int current = alignIndex(item), bw = (colW - 10 - 8 - 2 * 3) / 3;
            for (int i = 0; i < 3; i++) {
                int bx = colX + 5 + i * (bw + 3);
                int alignY = by + (night() ? 18 : 19);
                look.button(g, bx, alignY, bw, btnH(), labels[i], i == current, mouseX, mouseY);
                final int index = i;
                zones.add(new Zone(bx, alignY, bw, btnH(), () -> setAlign(item, index)));
            }
            by += 40 + 5;
        }

        if (item == Item.POINTER) {
            by = block(g, look, by, 22);
            look.toggle(g, colX + 8, by + 4, "Две строки", MapSlotLink.twoLines(), mouseX, mouseY);
            zones.add(new Zone(colX + 4, by + 1, colW - 8, 20, MapSlotLink::toggleTwoLines));
            by += 22 + 5;
        }

        var lines = font.split(Component.literal("Размер меняется и на макете: тяни окно за край или угол."), colW - 8);
        for (int i = 0; i < Math.min(3, lines.size()); i++) g.text(font, lines.get(i), colX + 4, by + 2 + i * 10, look.muted(), false);
    }

    /** One settings block of the details column; returns its top y. */
    private int block(GuiGraphicsExtractor g, SettingsHooks.Look look, int y, int h) {
        if (night()) {
            NightKit.card(g, colX, y, colW, h, NightShell.RAISE);
            return y;
        }
        g.fill(colX, y, colX + colW, y + h, look.paper());
        BingoDraw.border(g, colX, y, colW, h, 1, look.line());
        return y;
    }

    private boolean night() { return options.theme().night(); }

    /** Button height of the right column: 18 like the night pages, 16 in the other themes. */
    private int btnH() { return night() ? 18 : 16; }

    private int headBtnY() { return night() ? 4 : 5; }

    /** Header block (26 high) of the right column: night = raised card with a 3 px left bar, else card with a gold ring. */
    private void header(GuiGraphicsExtractor g, SettingsHooks.Look look, int by, int bar) {
        if (night()) {
            NightKit.card(g, colX, by, colW, 26, NightShell.RAISE);
            g.fill(colX + 2, by + 2, colX + 5, by + 24, bar);
            return;
        }
        g.fill(colX, by, colX + colW, by + 26, look.card());
        BingoDraw.border(g, colX, by, colW, 26, 1, GOLD);
        g.fill(colX + 1, by + 1, colX + 4, by + 25, bar);
    }

    private void drawCardMock(GuiGraphicsExtractor g, float[] r) {
        int x0 = Math.round(r[0]), y0 = Math.round(r[1]), w = Math.round(r[2]), h = Math.round(r[3]);
        g.fill(x0, y0, x0 + w, y0 + h, 0xC0204A58);
        int cell = Math.max(1, (w - 8) / 5);
        for (int row = 0; row < 5; row++) for (int col = 0; col < 5; col++) {
            int cx = x0 + 4 + col * cell, cy = y0 + 14 + row * cell;
            g.fill(cx, cy, cx + cell - 2, cy + cell - 2, (row + col) % 2 == 0 ? 0xFF3C6E7C : 0xFF2E5663);
        }
    }

    private String sizeText(Item item) {
        return switch (item) {
            case BINGO -> {
                if (ownCard()) yield options.cardHud().enabled() ? options.cardHud().percent() + "%" : "выкл";
                var p = BingoBridge.cardPlacement();
                yield p == null ? "-" : Math.round(p.scale() * 100 / 5f) * 5 + "%";
            }
            case PLATE -> options.eventHudEnabled() ? options.eventHudPercent() + "%" : "выкл";
            case SCORE, TIME, INFO -> enabled(item) ? MatchPanelsHud.panel(options, kind(item)).percent() + "%" : "выкл";
            default -> MapSlotLink.available() ? MapSlotLink.sizeText() : "-";
        };
    }

    // ---- input ----

    /** The element under the mouse and which of its edges are grabbed (topmost element first). Grab zones keep a constant size in mock pixels. */
    private Hit hit(double mx, double my) {
        if (mx < miniX || mx >= miniX + miniW || my < miniY || my >= miniY + miniH) return null;
        float kz = zoomK();
        Item[] order = {Item.POINTER, Item.INFO, Item.TIME, Item.SCORE, Item.PLATE, Item.BINGO};
        for (Item item : order) {
            float[] r = rect(item);
            if (r == null) continue;
            float l = sx(r[0]), t = sy(r[1]), rr = l + r[2] * kz, b = t + r[3] * kz;
            if (mx < l - 3 || mx > rr + 3 || my < t - 3 || my > b + 3) continue;
            float zx = Math.clamp((rr - l) / 3f, 2.5f, 5f), zy = Math.clamp((b - t) / 3f, 2.5f, 5f);
            int edges = 0;
            if (mx < l + zx) edges |= E_L; else if (mx > rr - zx) edges |= E_R;
            if (my < t + zy) edges |= E_T; else if (my > b - zy) edges |= E_B;
            return new Hit(item, edges);
        }
        return null;
    }

    @Override
    public boolean click(double mx, double my, int button) {
        boolean left = button == com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT;
        if (!left) {
            // right / middle drag pans the zoomed mock from anywhere inside it
            if (mx >= miniX && mx < miniX + miniW && my >= miniY && my < miniY + miniH) {
                panning = true;
                panLeft = false;
                panTravel = 0;
                return true;
            }
            return false;
        }
        panning = false; // a left press takes over from a right / middle pan
        for (int i = zones.size() - 1; i >= 0; i--) {
            var z = zones.get(i);
            if (mx >= z.x() && mx < z.x() + z.w() && my >= z.y() && my < z.y() + z.h()) {
                z.action().run();
                return true;
            }
        }
        // grab an element on the miniature: inside = move, edge or corner = scale
        Hit hit = hit(mx, my);
        if (hit != null) {
            float[] r = rect(hit.item());
            selected = hit.item();
            moments = false;
            dragging = hit.item();
            dragEdges = hit.edges();
            dragStart = r;
            dragPercent = lastPercent = percent(hit.item());
            grabX = gameX(mx) - r[0];
            grabY = gameY(my) - r[1];
            return true;
        }
        if (mx >= miniX && mx < miniX + miniW && my >= miniY && my < miniY + miniH) {
            // empty screen: dragging pans the view, a plain click goes back to the list (on release)
            panning = true;
            panLeft = true;
            panTravel = 0;
            return true;
        }
        return false;
    }

    @Override
    public boolean drag(double mx, double my, double dx, double dy) {
        if (panning) {
            panTravel += Math.abs(dx) + Math.abs(dy);
            viewX -= (float) (dx / zoomK());
            viewY -= (float) (dy / zoomK());
            clampView();
            return true;
        }
        if (dragging == null) return false;
        double sx = gameX(mx), sy = gameY(my);
        if (dragEdges != 0) {
            resizeDrag(sx, sy);
            return true;
        }
        float[] r = rect(dragging);
        if (r == null) return true;
        float left = (float) Math.clamp(sx - grabX, 0, Math.max(0, screenW - r[2]));
        float top = (float) Math.clamp(sy - grabY, 0, Math.max(0, screenH - r[3]));
        if (magnetActive()) {
            float threshold = SNAP_PX / zoomK();
            left = snapAxis(left, new float[] {0, r[2] / 2f, r[2]}, targets(dragging, true), threshold);
            top = snapAxis(top, new float[] {0, r[3] / 2f, r[3]}, targets(dragging, false), threshold);
            left = Math.clamp(left, 0, Math.max(0, screenW - r[2]));
            top = Math.clamp(top, 0, Math.max(0, screenH - r[3]));
        }
        moveTo(dragging, left, top, r[2], r[3]);
        return true;
    }

    /** Edge or corner drag: the new size follows the mouse, the opposite side stays put, the aspect ratio is kept. */
    private void resizeDrag(double gx, double gy) {
        float[] r0 = dragStart;
        if (r0 == null || r0[2] <= 0 || r0[3] <= 0) return;
        float right = r0[0] + r0[2], bottom = r0[1] + r0[3];
        double rx = Double.NaN, ry = Double.NaN;
        if ((dragEdges & E_R) != 0) rx = (gx - r0[0]) / r0[2];
        else if ((dragEdges & E_L) != 0) rx = (right - gx) / r0[2];
        if ((dragEdges & E_B) != 0) ry = (gy - r0[1]) / r0[3];
        else if ((dragEdges & E_T) != 0) ry = (bottom - gy) / r0[3];
        double ratio = Double.isNaN(rx) ? ry : Double.isNaN(ry) ? rx : Math.abs(rx - 1) >= Math.abs(ry - 1) ? rx : ry;
        if (Double.isNaN(ratio)) return;
        if (magnetActive()) ratio = snapRatio(r0, ratio);
        int p = (int) Math.round(dragPercent * ratio / 5.0) * 5;
        int fit = (int) Math.floor(Math.min((screenW - 2 * MatchEventHud.edgeMargin()) / r0[2],
            (screenH - MatchEventHud.topMargin() - MatchEventHud.edgeMargin()) / r0[3]) * dragPercent / 5.0) * 5;
        p = Math.clamp(p, JournalOptions.HUD_MIN_PERCENT, Math.max(JournalOptions.HUD_MIN_PERCENT, Math.min(maxPercent(dragging), fit)));
        if (p == lastPercent) return;
        lastPercent = p;
        applyScale(dragging, r0, dragPercent, p, (dragEdges & E_L) != 0, (dragEdges & E_T) != 0);
    }

    /**
     * Magnet while scaling: the position of the grabbed edge that the current ratio would give (not the mouse, which at an
     * aspect-locked corner is not on that edge for the other axis) is compared with the snap lines; when one is within the
     * threshold and the 5 % step nearest to the scale that reaches it really lands on the line, that scale is used.
     */
    private double snapRatio(float[] r0, double ratio) {
        double threshold = SNAP_PX / zoomK(), eps = Math.max(0.02, 0.75 / zoomK()), best = threshold, snapped = ratio;
        float right = r0[0] + r0[2], bottom = r0[1] + r0[3];
        for (boolean vertical : new boolean[] {true, false}) {
            int hi = vertical ? E_R : E_B, lo = vertical ? E_L : E_T;
            if ((dragEdges & (hi | lo)) == 0) continue;
            boolean high = (dragEdges & hi) != 0;
            double origin = vertical ? r0[0] : r0[1], len = vertical ? r0[2] : r0[3], far = vertical ? right : bottom;
            double edge = high ? origin + len * ratio : far - len * ratio;
            for (Target t : targets(dragging, vertical)) {
                double d = Math.abs(edge - t.pos());
                if (d >= best) continue;
                double next = high ? (t.pos() - origin) / len : (far - t.pos()) / len;
                if (next <= 0) continue;
                double stepped = Math.round(dragPercent * next / 5.0) * 5.0 / dragPercent;
                if (stepped <= 0) continue;
                double landed = high ? origin + len * stepped : far - len * stepped;
                if (Math.abs(landed - t.pos()) > eps) continue;
                best = d;
                snapped = next;
            }
        }
        return snapped;
    }

    @Override
    public boolean release(double mx, double my) {
        if (panning) {
            panning = false;
            if (panLeft && panTravel <= 3) selected = null;
            return true;
        }
        if (dragging == null) return false;
        var item = dragging;
        dragging = null;
        dragEdges = 0;
        dragStart = null;
        saveExternal(item);
        return true;
    }

    @Override
    public boolean scroll(double mx, double my, double amount) {
        if (amount == 0 || mx < miniX || mx >= miniX + miniW || my < miniY || my >= miniY + miniH) return false;
        zoomTo(zoomPct + (amount > 0 ? ZOOM_STEP : -ZOOM_STEP), mx, my);
        return true;
    }

    @Override
    public void closed() {
        zoomPct = ZOOM_MIN;
        viewX = viewY = 0;
        panning = false;
        dragging = null;
        dragEdges = 0;
        dragStart = null;
        hover = null;
    }
}
