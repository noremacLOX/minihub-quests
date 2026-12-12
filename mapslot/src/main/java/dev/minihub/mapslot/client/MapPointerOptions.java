package dev.minihub.mapslot.client;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Where the map pointer sits and how it looks. Saved in config/minihub-mapslot.json.
 * The card is glued to an anchor (an edge or the middle of the screen) plus a pixel offset,
 * so it grows away from that edge when the text gets longer.
 */
public final class MapPointerOptions {
    public static final float[] SIZES = {.5f, .6f, .7f, .8f, .9f, 1f, 1.1f, 1.25f, 1.5f, 1.75f, 2f};
    public static final int MARGIN = 6;
    public static final int MAGNET = 6;
    private static final Logger LOG = LoggerFactory.getLogger("minihub_mapslot");
    private static final Gson JSON = new GsonBuilder().setPrettyPrinting().create();
    private static MapPointerOptions instance;

    public enum Anchor { START, CENTER, END }

    public enum Align {
        AUTO("авто"), LEFT("влево"), RIGHT("вправо");

        public final String label;

        Align(String label) {
            this.label = label;
        }
    }

    public enum Preset {
        RIGHT_CENTER("Справа, центр", Anchor.END, Anchor.CENTER, 0, 0),
        RIGHT_BOTTOM("Справа, низ", Anchor.END, Anchor.END, 0, 0),
        LEFT_BOTTOM("Слева, низ", Anchor.START, Anchor.END, 0, 0),
        LEFT_CENTER("Слева, центр", Anchor.START, Anchor.CENTER, 0, 0),
        ABOVE_HOTBAR("Над хотбаром", Anchor.CENTER, Anchor.END, 0, -62),
        TOP_CENTER("Сверху, центр", Anchor.CENTER, Anchor.START, 0, 0);

        public final String label;
        final Anchor x;
        final Anchor y;
        final int offsetX;
        final int offsetY;

        Preset(String label, Anchor x, Anchor y, int offsetX, int offsetY) {
            this.label = label;
            this.x = x;
            this.y = y;
            this.offsetX = offsetX;
            this.offsetY = offsetY;
        }
    }

    // Defaults chosen by the server owner (2026-12-09): top center, one line, 60%.
    public Anchor anchorX = Anchor.CENTER;
    public Anchor anchorY = Anchor.START;
    public int offsetX;
    public int offsetY;
    public int size = 1;
    /** Size in percent, 5 % steps (50-200); 0 = use the old size index above. */
    public int percent;
    public Align align = Align.AUTO;
    public boolean twoLines = false;

    public static MapPointerOptions get() {
        if (instance == null) instance = load();
        return instance;
    }

    public float scale() {
        if (percent > 0) return percent / 100f;
        return SIZES[Math.clamp(size, 0, SIZES.length - 1)];
    }

    private int currentPercent() {
        return Math.round(scale() * 100 / 5f) * 5;
    }

    /** step = number of 5 % clicks, range 50-200 %. */
    public boolean canResize(int step) {
        int next = currentPercent() + step * 5;
        return next >= 50 && next <= 200;
    }

    public void resize(int step) {
        if (canResize(step)) percent = currentPercent() + step * 5;
    }

    public void apply(Preset preset) {
        anchorX = preset.x;
        anchorY = preset.y;
        offsetX = preset.offsetX;
        offsetY = preset.offsetY;
    }

    public void reset() {
        var fresh = new MapPointerOptions();
        anchorX = fresh.anchorX;
        anchorY = fresh.anchorY;
        offsetX = fresh.offsetX;
        offsetY = fresh.offsetY;
        size = fresh.size;
        percent = fresh.percent;
        align = fresh.align;
        twoLines = fresh.twoLines;
    }

    public void cycleAlign() {
        align = Align.values()[(align.ordinal() + 1) % Align.values().length];
    }

    /** Arrow and text on the right side, text right-aligned. */
    public boolean rightAligned() {
        return align == Align.RIGHT || align == Align.AUTO && anchorX == Anchor.END;
    }

    public void nudge(int dx, int dy) {
        offsetX += dx;
        offsetY += dy;
    }

    /** Left edge on screen for a card of the given on-screen width. */
    public int left(int screenWidth, int width) {
        int value = base(anchorX, screenWidth, width) + offsetX;
        return Math.clamp(value, 0, Math.max(0, screenWidth - width));
    }

    public int top(int screenHeight, int height) {
        int value = base(anchorY, screenHeight, height) + offsetY;
        return Math.clamp(value, 0, Math.max(0, screenHeight - height));
    }

    /** Places the card at a dragged position: picks the nearest anchor and snaps to it when close. */
    public void dragTo(int left, int top, int width, int height, int screenWidth, int screenHeight) {
        anchorX = nearest(left + width / 2f, screenWidth);
        anchorY = nearest(top + height / 2f, screenHeight);
        offsetX = snap(left - base(anchorX, screenWidth, width));
        offsetY = snap(top - base(anchorY, screenHeight, height));
    }

    private static Anchor nearest(float center, int screen) {
        if (center < screen / 3f) return Anchor.START;
        if (center > screen * 2 / 3f) return Anchor.END;
        return Anchor.CENTER;
    }

    private static int snap(int offset) {
        return Math.abs(offset) <= MAGNET ? 0 : offset;
    }

    private static int base(Anchor anchor, int screen, int size) {
        return switch (anchor) {
            case START -> MARGIN;
            case CENTER -> (screen - size) / 2;
            case END -> screen - MARGIN - size;
        };
    }

    public void save() {
        try {
            Files.createDirectories(file().getParent());
            Files.writeString(file(), JSON.toJson(this));
        } catch (IOException | RuntimeException failure) {
            LOG.warn("Could not save {}", file(), failure);
        }
    }

    private static MapPointerOptions load() {
        try {
            if (Files.exists(file())) {
                var loaded = JSON.fromJson(Files.readString(file()), MapPointerOptions.class);
                if (loaded != null) {
                    var fresh = new MapPointerOptions();
                    if (loaded.anchorX == null) loaded.anchorX = fresh.anchorX;
                    if (loaded.anchorY == null) loaded.anchorY = fresh.anchorY;
                    if (loaded.align == null) loaded.align = fresh.align;
                    loaded.size = Math.clamp(loaded.size, 0, SIZES.length - 1);
                    if (loaded.percent > 0) loaded.percent = Math.clamp(Math.round(loaded.percent / 5f) * 5, 50, 200);
                    return loaded;
                }
            }
        } catch (IOException | RuntimeException failure) {
            LOG.warn("Could not read {}", file(), failure);
        }
        return new MapPointerOptions();
    }

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("minihub-mapslot.json");
    }
}
