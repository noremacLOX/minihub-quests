package dev.minihub.questwire;

import com.google.gson.Gson;
import com.google.gson.JsonSyntaxException;
import java.io.IOException;
import java.util.Base64;

/** Export / import format of one effect: {@code *.mhfx.json}. Price, sold, author and id are not part of it. */
public final class EffectFile {
    public static final String FORMAT = "minihub-effect";
    public static final int VERSION = 1;
    public static final int MAX_FILE = 16 * 1024;
    private static final Gson GSON = new Gson();

    private EffectFile() {}

    record Body(String format, int version, String name, String kind, int frames, int fps, String particle, int rgb,
            String preset, int count, int speed, int size, int height, int spread, boolean glow, boolean fade,
            String sound, String png) {}

    public record Loaded(EffectDef def, byte[] png) {}

    public static String write(EffectDef d, byte[] png) {
        var m = d.motion();
        return GSON.toJson(new Body(FORMAT, VERSION, d.name(), d.kind().name(), d.frames(), d.fps(), d.particle(), d.rgb(),
            m.preset().name(), m.count(), m.speed(), m.size(), m.height(), m.spread(), m.glow(), m.fade(), d.sound().name(),
            png == null || png.length == 0 ? "" : Base64.getEncoder().encodeToString(png)));
    }

    /** Parses and clamps; the result still goes through normal server validation. */
    public static Loaded read(String json) throws IOException {
        if (json == null || json.length() > MAX_FILE) throw new IOException("Файл слишком большой");
        Body b;
        try { b = GSON.fromJson(json, Body.class); } catch (JsonSyntaxException failure) { throw new IOException("Это не файл эффекта"); }
        if (b == null || !FORMAT.equals(b.format)) throw new IOException("Это не файл эффекта");
        if (b.version != VERSION) throw new IOException("Версия файла не поддерживается: " + b.version);
        var kind = parse(EffectDef.Kind.values(), b.kind, EffectDef.Kind.TEXTURE);
        var motion = new EffectDef.Motion(parse(EffectDef.Preset.values(), b.preset, EffectDef.Preset.RING), b.count, b.speed,
            b.size, b.height, b.spread, b.glow, b.fade).clamped();
        byte[] png = new byte[0];
        String hash = "";
        if (kind == EffectDef.Kind.TEXTURE) {
            try {
                png = EffectPng.canonical(Base64.getDecoder().decode(b.png == null ? "" : b.png));
            } catch (IllegalArgumentException failure) { throw new IOException("Повреждённый рисунок в файле"); }
            hash = EffectPng.hash(png);
        }
        var def = new EffectDef("c_00000000", b.name == null ? "" : b.name, kind, b.frames, b.fps, b.particle == null ? "" : b.particle,
            b.rgb, motion, parse(EffectDef.Sound.values(), b.sound, EffectDef.Sound.NONE), 50, false, "", 1, hash).normalized();
        return new Loaded(def, png);
    }

    private static <E extends Enum<E>> E parse(E[] values, String name, E fallback) {
        for (E v : values) if (v.name().equals(name)) return v;
        return fallback;
    }
}
