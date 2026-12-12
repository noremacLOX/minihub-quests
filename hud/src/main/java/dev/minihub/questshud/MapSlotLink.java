package dev.minihub.questshud;

import java.lang.reflect.Method;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/** The map pointer card of the mapslot module, read and driven through reflection (absent when the module is not installed). */
final class MapSlotLink {
    private static Object options;
    private static Class<?> optionsClass, pointerClass;

    static boolean available() {
        if (!FabricLoader.getInstance().isModLoaded("minihub_mapslot")) return false;
        try {
            if (options == null) {
                optionsClass = Class.forName("dev.minihub.mapslot.client.MapPointerOptions");
                pointerClass = Class.forName("dev.minihub.mapslot.client.MapPointer");
                options = optionsClass.getMethod("get").invoke(null);
            }
            return options != null;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return false;
        }
    }

    private static Object call(String name, Class<?>[] types, Object... args) throws ReflectiveOperationException {
        Method m = optionsClass.getMethod(name, types);
        return m.invoke(options, args);
    }

    private static float[] lastSize;

    static float[] rect(int sw, int sh) {
        try {
            // size comes from the last drawn sample card; before the first draw use a typical one
            float scale = (Float) call("scale", new Class<?>[0]);
            float w = lastSize != null ? lastSize[0] : 150 * scale, h = lastSize != null ? lastSize[1] : 19 * scale;
            int left = (Integer) call("left", new Class<?>[] {int.class, int.class}, sw, Math.round(w));
            int top = (Integer) call("top", new Class<?>[] {int.class, int.class}, sh, Math.round(h));
            return new float[] {left, top, w, h};
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
    }

    static void drawSample(GuiGraphicsExtractor g, net.minecraft.client.gui.Font font, int sw, int sh) {
        try {
            Object card = pointerClass.getField("SAMPLE").get(null);
            for (Method m : pointerClass.getMethods()) {
                if (m.getName().equals("draw") && m.getParameterCount() == 6) {
                    Object box = m.invoke(null, g, font, card, options, sw, sh);
                    Class<?> bc = box.getClass();
                    lastSize = new float[] {((Number) bc.getMethod("width").invoke(box)).floatValue(),
                        ((Number) bc.getMethod("height").invoke(box)).floatValue()};
                    return;
                }
            }
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // the box outline still shows where it is
        }
    }

    static void dragTo(int left, int top, int w, int h, int sw, int sh) {
        try {
            call("dragTo", new Class<?>[] {int.class, int.class, int.class, int.class, int.class, int.class}, left, top, w, h, sw, sh);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // keep the old position
        }
    }

    static boolean twoLines() {
        try { return (Boolean) optionsClass.getField("twoLines").get(options); } catch (ReflectiveOperationException | RuntimeException e) { return false; }
    }

    static String alignLabel() {
        try { return String.valueOf(optionsClass.getField("align").get(options).getClass().getField("label").get(optionsClass.getField("align").get(options))); }
        catch (ReflectiveOperationException | RuntimeException e) { return "-"; }
    }

    static void toggleTwoLines() {
        try { optionsClass.getField("twoLines").setBoolean(options, !twoLines()); save(); } catch (ReflectiveOperationException | RuntimeException ignored) { /* keep */ }
    }

    static void cycleAlign() {
        try { call("cycleAlign", new Class<?>[0]); save(); } catch (ReflectiveOperationException | RuntimeException ignored) { /* keep */ }
    }

    /** Size in percent (5 % steps), 100 when unknown. */
    static int percent() {
        try { return Math.round((Float) call("scale", new Class<?>[0]) * 100 / 5f) * 5; } catch (ReflectiveOperationException | RuntimeException e) { return 100; }
    }

    /** Resizes in 5 % steps towards the target without saving (call {@link #save} when the drag ends). */
    static void setPercent(int target) {
        for (int guard = 0; guard < 40; guard++) {
            int now = percent();
            if (now == target) return;
            int step = target > now ? 1 : -1;
            if (!canResize(step)) return;
            try { call("resize", new Class<?>[] {int.class}, step); } catch (ReflectiveOperationException | RuntimeException e) { return; }
        }
    }

    /** Text alignment of the card: AUTO, LEFT or RIGHT (the module has no centred variant). */
    static String alignName() {
        try { return String.valueOf(optionsClass.getField("align").get(options)); } catch (ReflectiveOperationException | RuntimeException e) { return "AUTO"; }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    static void setAlign(String name) {
        try {
            Class<?> type = optionsClass.getField("align").getType();
            optionsClass.getField("align").set(options, Enum.valueOf((Class) type, name));
            save();
        } catch (ReflectiveOperationException | RuntimeException ignored) { /* keep */ }
    }

    static void save() {
        try { call("save", new Class<?>[0]); } catch (ReflectiveOperationException | RuntimeException ignored) { /* not saved */ }
    }

    static String sizeText() {
        try { return Math.round((Float) call("scale", new Class<?>[0]) * 100) + "%"; } catch (ReflectiveOperationException | RuntimeException e) { return "-"; }
    }

    static boolean canResize(int step) {
        try { return available() && (Boolean) call("canResize", new Class<?>[] {int.class}, step); } catch (ReflectiveOperationException | RuntimeException e) { return false; }
    }

    static void resize(int step) {
        try { call("resize", new Class<?>[] {int.class}, step); save(); } catch (ReflectiveOperationException | RuntimeException ignored) { /* keep */ }
    }

    /**
     * Anchors the pointer bottom-centre (the module's "above hotbar" anchors) with its bottom edge at bottomEdge, so it keeps
     * its place when the text gets longer or shorter: it grows sideways around the centre and upwards.
     */
    static void placeAbove(int bottomEdge, int screenH) {
        if (!available()) return;
        try {
            Class<?> presetClass = Class.forName("dev.minihub.mapslot.client.MapPointerOptions$Preset");
            @SuppressWarnings({"unchecked", "rawtypes"})
            Object preset = Enum.valueOf((Class) presetClass, "ABOVE_HOTBAR");
            call("apply", new Class<?>[] {presetClass}, preset);
            int margin = optionsClass.getField("MARGIN").getInt(null);
            optionsClass.getField("offsetY").setInt(options, bottomEdge - (screenH - margin));
            save();
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // keep the old position
        }
    }

    /** True while the pointer still sits where the module puts it by default (the player has not moved it). */
    static boolean atDefault() {
        if (!available()) return false;
        try {
            Object fresh = optionsClass.getDeclaredConstructor().newInstance();
            for (String name : new String[] {"anchorX", "anchorY", "offsetX", "offsetY"}) {
                var field = optionsClass.getField(name);
                if (!java.util.Objects.equals(field.get(options), field.get(fresh))) return false;
            }
            return true;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return false;
        }
    }

    private MapSlotLink() {}
}
