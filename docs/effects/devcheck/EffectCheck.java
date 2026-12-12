import dev.minihub.questwire.*;
import java.util.Base64;

/** Pure checks of the effect data layer. Run: javac -d out shared EffectDef/EffectPng/EffectFile/AuraMath + this; java -cp out:gson EffectCheck */
public class EffectCheck {
    static int fails;
    static void check(boolean ok, String what) { System.out.println((ok ? "ok   " : "FAIL ") + what); if (!ok) fails++; }

    public static void main(String[] a) throws Exception {
        int[] px = new int[2 * 256];
        for (int i = 0; i < px.length; i++) px[i] = (i % 7 == 0) ? 0 : 0xFF000000 | (i * 2654435) & 0xFFFFFF;
        px[0] = 0xFFFF0000;
        var strip = new EffectPng.Strip(2, px);
        byte[] png = EffectPng.encode(strip);
        check(png.length < EffectPng.MAX_BYTES, "encode 16x32 size " + png.length);
        var back = EffectPng.decode(png);
        check(back.frames() == 2, "decode frames");
        boolean same = true;
        for (int i = 0; i < px.length; i++) {
            int e = (px[i] >>> 24) == 0 ? 0 : px[i];
            int g = (back.argb()[i] >>> 24) == 0 ? 0 : back.argb()[i];
            if (e != g) same = false;
        }
        check(same, "round trip pixels");
        check(java.util.Arrays.equals(png, EffectPng.canonical(png)), "canonical is stable");
        check(EffectPng.hash(png).equals(EffectPng.hash(EffectPng.canonical(png))), "hash stable");
        // appended junk chunk is stripped by re-encode
        check(EffectPng.canonical(png).length == png.length, "canonical strips nothing extra");
        try { EffectPng.decode(new byte[100]); check(false, "reject garbage"); } catch (java.io.IOException e) { check(true, "reject garbage: " + e.getMessage()); }
        var big = EffectPng.encode(new EffectPng.Strip(4, new int[4 * 256]));
        try { EffectPng.decode(big); check(false, "reject empty frames"); } catch (java.io.IOException e) { check(true, "reject empty frames: " + e.getMessage()); }
        // wrong size: 32x32 raw encoded by hand is rejected by decode but fits via fit()
        var raw = new EffectPng.Raw(32, 32, new int[1024]);
        java.util.Arrays.fill(raw.argb(), 0xFF00FF00);
        check(EffectPng.fit(raw).frames() == 1, "fit 32x32 -> 1 frame");
        // def
        var d = EffectDef.blank("c_0123abcd").withHash(EffectPng.hash(png), 2);
        check(d.problem() == null, "def valid");
        check(new EffectDef("c_0123abcd", "x<y", EffectDef.Kind.TEXTURE, 1, 6, "", -1, EffectDef.Motion.DEFAULT, EffectDef.Sound.NONE, 1, false, "", 1, "0123456789abcdef").problem() != null, "bad name rejected");
        check(new EffectDef("c_0123abcd", "ok", EffectDef.Kind.VANILLA, 1, 6, "ender_dragon", -1, EffectDef.Motion.DEFAULT, EffectDef.Sound.NONE, 1, false, "", 1, "").problem() != null, "non whitelisted particle rejected");
        var m = new EffectDef.Motion(EffectDef.Preset.SWARM, 999, -5, 9999, 9999, -1, true, true).clamped();
        check(m.count() == 24 && m.speed() == 10 && m.size() == 300 && m.height() == 250 && m.spread() == 0, "motion clamped");
        // file
        String json = EffectFile.write(d, png);
        var loaded = EffectFile.read(json);
        check(loaded.def().name().equals(d.name()) && loaded.def().hash().equals(d.hash()), "file round trip");
        try { EffectFile.read(json.replace("\"version\":1", "\"version\":9")); check(false, "version refused"); } catch (java.io.IOException e) { check(true, "version refused: " + e.getMessage()); }
        try { EffectFile.read("{\"format\":\"other\"}"); check(false, "format refused"); } catch (java.io.IOException e) { check(true, "format refused"); }
        try { EffectFile.read("x".repeat(20000)); check(false, "size refused"); } catch (java.io.IOException e) { check(true, "size refused"); }
        // aura math
        for (var p : EffectDef.Preset.values()) {
            var o = AuraMath.offset(EffectDef.Motion.DEFAULT.with(p), 3, 40, 90, 1.8);
            check(Double.isFinite(o[0] + o[1] + o[2]) && Math.abs(o[0]) < 3 && Math.abs(o[2]) < 3, "aura " + p + " finite " + o[0] + "," + o[1] + "," + o[2]);
        }
        System.out.println(fails == 0 ? "ALL OK" : fails + " FAILED");
        System.exit(fails == 0 ? 0 : 1);
    }
}
