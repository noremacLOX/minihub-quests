package dev.minihub.questshud;

import com.google.gson.Gson;
import com.google.gson.annotations.SerializedName;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

final class JournalOptions {
    private static final Logger LOG = LoggerFactory.getLogger("MiniHub Quests HUD");
    private static final Gson JSON = new Gson();
    private static final int INVENTORY_WIDTH = 176;
    private static final int SLOT_WIDTH = 18;
    private static final WindowSize DEFAULT = WindowSize.EXTRA_LARGE;

    enum WindowSize {
        INVENTORY("Как инвентарь", 0),
        @SerializedName(value = "MEDIUM", alternate = "ONE_EXTRA")
        MEDIUM("На 4 клетки шире", 4),
        @SerializedName(value = "LARGE", alternate = "TWO_EXTRA")
        LARGE("На 8 клеток шире", 8),
        @SerializedName(value = "EXTRA_LARGE", alternate = "THREE_EXTRA")
        EXTRA_LARGE("На 11 клеток шире", 11),
        WIDE("На 14 клеток шире", 14),
        WIDEST("На 16 клеток шире", 16);

        final String label;
        final int width;

        WindowSize(String label, int extraSlots) {
            this.label = label;
            this.width = INVENTORY_WIDTH + SLOT_WIDTH * extraSlots;
        }
    }

    private final Path file;
    private WindowSize size = DEFAULT;
    /** Window size in percent of the default frame (374 px wide); 5 % steps, clamped to the screen by {@link WindowFrame}. */
    private int sizePercent = 100;
    static final int MIN_PERCENT = 50;
    private static final int PERCENT_BASE_WIDTH = INVENTORY_WIDTH + SLOT_WIDTH * 11;
    private HintSize hint = HintSize.NORMAL;
    /** Inverted pull tab colours (open tab dark, closed ones light); read live by {@link PullTabs}. */
    private boolean invertedTabs = true;
    enum Accent {
        GOLD("Золото", 0xFFFFC93C, 0xFFFFD668), MINT("Мята", 0xFF4ADE80, 0xFF79ED9E),
        SKY("Небо", 0xFF4CC2FF, 0xFF80D6FF), ROSE("Роза", 0xFFFF5D73, 0xFFFF8B9B);

        final String label;
        final int color, hover;
        Accent(String label, int color, int hover) {
            this.label = label;
            this.color = color;
            this.hover = hover;
        }
    }

    private Accent accent = Accent.GOLD;
    private int cellSound, winFx;
    Accent accent() { return accent; }
    void setAccent(Accent value) { if (accent != value) { accent = value; save(); } }
    int cellSound() { return cellSound; }
    int winFx() { return winFx; }
    void setCellSound(int value) { cellSound = Math.clamp(value, 0, 3); save(); }
    void setWinFx(int value) { winFx = Math.clamp(value, 0, 3); save(); }

    private MenuTheme theme = MenuTheme.NIGHT;
    /** Event plate size in percent, 5 % steps; 0 = hidden (only from old settings). Old presets migrate on load. */
    private int eventHudPercent = 100;
    static final int HUD_MIN_PERCENT = 50, HUD_MAX_PERCENT = 200;
    private HudPosition eventHudPosition = HudPosition.TOP_RIGHT;
    /** Plate on-off, separate from its size (old files stored "hidden" as percent 0). */
    private boolean eventHudOn = true;
    /** Version of the one-time HUD layout (see {@link MatchPanelsHud#firstLayout}); older or missing = layout still to do. */
    static final int LAYOUT_VERSION = 2;
    private int layoutVersion;
    /**
     * Whether the one-time layout may also move the plate and the map pointer: yes without a config file and for a config of
     * the first build with these panels; a config older than the panels keeps a plate or pointer the player has moved.
     */
    private boolean layoutForce = true;

    /** Text alignment inside a HUD panel; every panel has its own default (the look before this setting existed). */
    enum Align {
        LEFT("Слева"), CENTER("По центру"), RIGHT("Справа");

        final String label;

        Align(String label) { this.label = label; }

        /** Left edge of a text of the given width inside [left, right]. */
        int x(int left, int right, int width) {
            return switch (this) {
                case LEFT -> left;
                case CENTER -> left + (right - left - width) / 2;
                case RIGHT -> right - width;
            };
        }

        static Align parse(String name, Align fallback) {
            if (name != null) for (Align a : values()) if (a.name().equalsIgnoreCase(name)) return a;
            return fallback;
        }
    }

    record HudPosition(double x, double y) {
        static final HudPosition TOP_RIGHT = new HudPosition(1, 0);

        HudPosition {
            x = Double.isFinite(x) ? Math.clamp(x, 0, 1) : 1;
            y = Double.isFinite(y) ? Math.clamp(y, 0, 1) : 0;
        }

        float left(int screenWidth, float width, int margin) {
            return margin + (float) x * Math.max(0, screenWidth - width - 2 * margin);
        }

        /**
         * Vertical position. y = 0 is the top margin, y = 1 the bottom margin and y = 0.5 is exactly the centre of the screen at any
         * screen size (the margins differ, so a plain linear mapping would drift off-centre by a few pixels); between them it is linear.
         */
        float top(int screenHeight, float height, int topMargin, int bottomMargin) {
            float lo = topMargin, hi = lo + Math.max(0, screenHeight - height - topMargin - bottomMargin), mid = (screenHeight - height) / 2f;
            if (mid <= lo || mid >= hi) return lo + (float) y * (hi - lo);
            return y <= 0.5 ? lo + (float) (y * 2) * (mid - lo) : mid + (float) ((y - 0.5) * 2) * (hi - mid);
        }

        /** Inverse of {@link #left} / {@link #top}: the position that puts a width x height box at (left, top); a centred box gives exactly 0.5. */
        static HudPosition fromRect(int screenWidth, int screenHeight, float left, float top, float width, float height,
                                    int margin, int topMargin, int bottomMargin) {
            double x = (left - margin) / Math.max(1, screenWidth - width - 2 * margin);
            if (Math.abs(left - (screenWidth - width) / 2f) < 0.02) x = 0.5;
            float lo = topMargin, hi = lo + Math.max(0, screenHeight - height - topMargin - bottomMargin), mid = (screenHeight - height) / 2f;
            double y;
            if (mid <= lo || mid >= hi) y = (top - lo) / Math.max(1, hi - lo);
            else if (Math.abs(top - mid) < 0.02) y = 0.5;
            else y = top <= mid ? (top - lo) / (mid - lo) / 2 : 0.5 + (top - mid) / (hi - mid) / 2;
            return new HudPosition(x, y);
        }
    }
    private final HudPanel scoreHud = new HudPanel(new HudPosition(1, 0.5), Align.LEFT);
    private final HudPanel timeHud = new HudPanel(new HudPosition(0.5, 0), Align.CENTER);
    /** Position null = automatic (centred above the hotbar). */
    private final HudPanel infoHud = new HudPanel(null, Align.CENTER);
    /** The card of our own engine: top-left at the margins, where the Стандарт layout puts the Bingo mod's card. */
    private final HudPanel cardHud = new HudPanel(new HudPosition(0, 0), Align.LEFT);
    /** Text alignment inside the event plate (the plate is not a HudPanel). */
    private Align eventHudAlign = Align.LEFT;
    /** "Моменты на экране": popups for captured cells, rival captures and "one cell to a line" (all on by default). */
    private boolean momentCapture = true, momentRival = true, momentNear = true;
    /** Magnet of the "Экран" page: panels snap to the screen centre, the margins and each other while dragged (on by default). */
    private boolean snapMagnet = true;
    private TeammateMarkerOptions markers = new TeammateMarkerOptions();

    /** One match panel (score / time / info / own card): on-off, position (null = automatic) and size in percent (5 % steps); every change is saved. */
    final class HudPanel {
        private boolean enabled = true;
        private HudPosition position;
        private int percent = 100;
        private final Align defaultAlign;
        private Align align;

        private HudPanel(HudPosition position, Align defaultAlign) {
            this.position = position;
            this.defaultAlign = defaultAlign;
            this.align = defaultAlign;
        }

        Align align() { return align; }

        Align defaultAlign() { return defaultAlign; }

        void setAlign(Align next) {
            if (next == null || next == align) return;
            align = next;
            save();
        }

        /** Percent snapped to 5 and kept inside the allowed range. */
        void setPercent(int next) {
            next = Math.clamp(Math.round(next / 5f) * 5, HUD_MIN_PERCENT, HUD_MAX_PERCENT);
            if (next == percent) return;
            percent = next;
            save();
        }

        boolean enabled() { return enabled; }

        HudPosition position() { return position; }

        int percent() { return percent; }

        float scale() { return percent / 100f; }

        void setEnabled(boolean on) { set(on, position); }

        void setPosition(HudPosition next) { set(enabled, next); }

        /** Sets both at once with a single save. */
        void set(boolean on, HudPosition next) {
            if (enabled == on && java.util.Objects.equals(position, next)) return;
            enabled = on;
            position = next;
            save();
        }

        boolean canAdjust(int step) {
            int next = percent + step * 5;
            return next >= HUD_MIN_PERCENT && next <= HUD_MAX_PERCENT;
        }

        void adjust(int step) {
            if (!canAdjust(step)) return;
            percent += step * 5;
            save();
        }
    }

    enum HintSize {
        HIDDEN(0), COMPACT(.6f), SMALL(.8f), NORMAL(1), LARGE(1.2f);

        final float scale;

        HintSize(float scale) {
            this.scale = scale;
        }
    }

    private enum EventHudSize {
        HIDDEN(0), COMPACT(.6f), SMALL(.8f), NORMAL(1), LARGE(1.2f);

        final float scale;

        EventHudSize(float scale) {
            this.scale = scale;
        }
    }

    JournalOptions(Path file) {
        this.file = file;
        PullTabs.inverted = true;
        if (Files.notExists(file)) return;
        try {
            var saved = JSON.fromJson(Files.readString(file), StoredOptions.class);
            if (saved != null && saved.windowSize() != null) size = saved.windowSize();
            // old presets migrate to a percentage of the default width; a stored percentage wins
            sizePercent = Math.max(MIN_PERCENT, Math.round(size.width * 100f / PERCENT_BASE_WIDTH / 5) * 5);
            if (saved != null && saved.windowPercent() != null) sizePercent = Math.max(MIN_PERCENT, saved.windowPercent());
            if (saved != null && saved.hintSize() != null) hint = saved.hintSize();
            if (saved != null && saved.invertedTabs() != null) PullTabs.inverted = invertedTabs = saved.invertedTabs();
            if (saved != null && saved.theme() != null) theme = saved.theme();
            if (saved != null && saved.eventHudSize() != null) eventHudPercent = Math.round(saved.eventHudSize().scale * 20) * 5;
            if (saved != null && saved.eventHudPercent() != null) eventHudPercent = saved.eventHudPercent() <= 0 ? 0
                : Math.clamp(Math.round(saved.eventHudPercent() / 5f) * 5, HUD_MIN_PERCENT, HUD_MAX_PERCENT);
            if (eventHudPercent == 0) { eventHudOn = false; eventHudPercent = 100; }
            if (saved != null && saved.eventHudOn() != null) eventHudOn = saved.eventHudOn();
            if (saved != null && saved.eventHudPosition() != null) eventHudPosition = saved.eventHudPosition();
            if (saved != null && saved.layoutVersion() != null) layoutVersion = saved.layoutVersion();
            layoutForce = saved == null || saved.scoreHudPosition() != null;
            if (saved != null) {
                load(scoreHud, saved.scoreHudEnabled(), saved.scoreHudPosition(), saved.scoreHudPercent());
                load(timeHud, saved.timeHudEnabled(), saved.timeHudPosition(), saved.timeHudPercent());
                load(infoHud, saved.infoHudEnabled(), saved.infoHudPosition(), saved.infoHudPercent());
                load(cardHud, saved.cardHudEnabled(), saved.cardHudPosition(), saved.cardHudPercent());
                scoreHud.align = Align.parse(saved.scoreHudAlign(), scoreHud.defaultAlign);
                timeHud.align = Align.parse(saved.timeHudAlign(), timeHud.defaultAlign);
                infoHud.align = Align.parse(saved.infoHudAlign(), infoHud.defaultAlign);
                eventHudAlign = Align.parse(saved.eventHudAlign(), Align.LEFT);
                if (saved.accent() != null) accent = saved.accent();
                cellSound = Math.clamp(saved.cellSound(), 0, 3);
                winFx = Math.clamp(saved.winFx(), 0, 3);
                if (saved.momentCapture() != null) momentCapture = saved.momentCapture();
                if (saved.momentRival() != null) momentRival = saved.momentRival();
                if (saved.momentNear() != null) momentNear = saved.momentNear();
                if (saved.snapMagnet() != null) snapMagnet = saved.snapMagnet();
            }
            if (saved != null && saved.markerOptions() != null) {
                markers = saved.markerOptions();
                markers.normalize();
            } else if (saved != null && saved.teammateMarkers() != null) {
                markers.enabled = saved.teammateMarkers();
            }
        } catch (IOException | RuntimeException failure) {
            LOG.warn("Could not load the journal settings from {}", file, failure);
        }
    }

    private static void load(HudPanel panel, Boolean enabled, HudPosition position, Integer percent) {
        if (enabled != null) panel.enabled = enabled;
        if (position != null) panel.position = position;
        if (percent != null) panel.percent = Math.clamp(Math.round(percent / 5f) * 5, HUD_MIN_PERCENT, HUD_MAX_PERCENT);
    }

    WindowSize size() {
        return size;
    }

    void setSize(WindowSize next) {
        if (size == next) return;
        size = next;
        save();
    }

    int sizePercent() { return sizePercent; }

    /** Sets the window size percentage (rounded to 5, at least {@link #MIN_PERCENT}); the screen limit is applied by the caller. */
    void setSizePercent(int percent) {
        int next = Math.max(MIN_PERCENT, Math.round(percent / 5f) * 5);
        if (next == sizePercent) return;
        sizePercent = next;
        save();
    }

    boolean invertedTabs() { return invertedTabs; }

    void setInvertedTabs(boolean on) {
        if (on == invertedTabs) return;
        invertedTabs = on;
        PullTabs.inverted = on;
        save();
    }

    HintSize hint() { return hint; }

    MenuTheme theme() { return theme; }

    void setTheme(MenuTheme next) {
        if (theme == next) return;
        theme = next;
        save();
    }

    TeammateMarkerOptions markers() { return markers; }

    void updateMarkers(java.util.function.Consumer<TeammateMarkerOptions> change) {
        change.accept(markers);
        markers.normalize();
        save();
    }

    void resetMarkers() {
        markers = new TeammateMarkerOptions();
        save();
    }

    HudPosition eventHudPosition() { return eventHudPosition; }

    void setEventHudPosition(HudPosition next) {
        if (eventHudPosition.equals(next)) return;
        eventHudPosition = next;
        save();
    }

    /** 0 while the plate is switched off. */
    float eventHudScale() { return eventHudOn ? eventHudPercent / 100f : 0; }

    int eventHudPercent() { return eventHudPercent; }

    /** step = number of 5 % clicks. */
    boolean canAdjustEventHudScale(int step) {
        int next = (eventHudPercent == 0 ? HUD_MIN_PERCENT - 5 : eventHudPercent) + step * 5;
        return next >= HUD_MIN_PERCENT && next <= HUD_MAX_PERCENT;
    }

    void adjustEventHudScale(int step) {
        if (!canAdjustEventHudScale(step)) return;
        eventHudPercent = (eventHudPercent == 0 ? HUD_MIN_PERCENT - 5 : eventHudPercent) + step * 5;
        save();
    }

    boolean eventHudEnabled() { return eventHudOn; }

    Align eventHudAlign() { return eventHudAlign; }

    void setEventHudAlign(Align next) {
        if (next == null || next == eventHudAlign) return;
        eventHudAlign = next;
        save();
    }

    /** Plate size in percent (snapped to 5, 50-200). */
    void setEventHudPercent(int next) {
        next = Math.clamp(Math.round(next / 5f) * 5, HUD_MIN_PERCENT, HUD_MAX_PERCENT);
        if (next == eventHudPercent) return;
        eventHudPercent = next;
        save();
    }

    boolean momentCapture() { return momentCapture; }

    boolean momentRival() { return momentRival; }

    boolean momentNear() { return momentNear; }

    void setMomentCapture(boolean on) { if (on != momentCapture) { momentCapture = on; save(); } }

    void setMomentRival(boolean on) { if (on != momentRival) { momentRival = on; save(); } }

    void setMomentNear(boolean on) { if (on != momentNear) { momentNear = on; save(); } }

    boolean snapMagnet() { return snapMagnet; }

    void setSnapMagnet(boolean on) { if (on != snapMagnet) { snapMagnet = on; save(); } }

    void setEventHudEnabled(boolean on) {
        if (on == eventHudOn) return;
        eventHudOn = on;
        save();
    }

    boolean layoutPending() { return layoutVersion < LAYOUT_VERSION; }

    boolean layoutForce() { return layoutForce; }

    void finishLayout() {
        layoutVersion = LAYOUT_VERSION;
        save();
    }

    HudPanel scoreHud() { return scoreHud; }

    HudPanel timeHud() { return timeHud; }

    HudPanel infoHud() { return infoHud; }

    HudPanel cardHud() { return cardHud; }

    boolean canAdjustHintSize(int step) {
        int index = hint.ordinal() + step;
        return index >= 0 && index < HintSize.values().length;
    }

    void adjustHintSize(int step) {
        if (!canAdjustHintSize(step)) return;
        hint = HintSize.values()[hint.ordinal() + step];
        save();
    }

    private void save() {
        try {
            Path folder = Files.createDirectories(file.toAbsolutePath().getParent());
            Path temp = Files.createTempFile(folder, "minihub-hud-", ".tmp");
            try {
                Files.writeString(temp, JSON.toJson(new StoredOptions(size, hint, theme, null, null, markers, eventHudPosition, sizePercent, eventHudPercent, invertedTabs,
                    scoreHud.enabled, scoreHud.position, scoreHud.percent, timeHud.enabled, timeHud.position, timeHud.percent, eventHudOn,
                    infoHud.enabled, infoHud.position, infoHud.percent, layoutVersion, cardHud.enabled, cardHud.position, cardHud.percent,
                    scoreHud.align.name(), timeHud.align.name(), infoHud.align.name(), eventHudAlign.name(),
                    momentCapture, momentRival, momentNear, snapMagnet, accent, cellSound, winFx)));
                try {
                    Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                } catch (AtomicMoveNotSupportedException ignored) {
                    Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
                }
            } finally {
                Files.deleteIfExists(temp);
            }
        } catch (IOException | RuntimeException failure) {
            LOG.warn("Could not save the journal settings to {}", file, failure);
        }
    }

    private record StoredOptions(WindowSize windowSize, HintSize hintSize, MenuTheme theme, EventHudSize eventHudSize,
                                 Boolean teammateMarkers, TeammateMarkerOptions markerOptions, HudPosition eventHudPosition, Integer windowPercent, Integer eventHudPercent, Boolean invertedTabs,
                                 Boolean scoreHudEnabled, HudPosition scoreHudPosition, Integer scoreHudPercent,
                                 Boolean timeHudEnabled, HudPosition timeHudPosition, Integer timeHudPercent, Boolean eventHudOn,
                                 Boolean infoHudEnabled, HudPosition infoHudPosition, Integer infoHudPercent, Integer layoutVersion,
                                 Boolean cardHudEnabled, HudPosition cardHudPosition, Integer cardHudPercent,
                                 String scoreHudAlign, String timeHudAlign, String infoHudAlign, String eventHudAlign,
                                 Boolean momentCapture, Boolean momentRival, Boolean momentNear, Boolean snapMagnet,
                                 Accent accent, int cellSound, int winFx) {}
}
