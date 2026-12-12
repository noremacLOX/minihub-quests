package dev.minihub.questshud;

import dev.minihub.questwire.AuraMath;
import dev.minihub.questwire.EffectDef;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;

/** Flat animated preview of an aura around a tiny player silhouette (shop banner, editor). */
final class EffectPreview {
    private EffectPreview() {}

    static double now() { return System.nanoTime() / 50_000_000.0; }

    static void draw(GuiGraphicsExtractor g, EffectDef def, Identifier tex, int x, int y, int w, int h, double t) {
        g.fillGradient(x, y, x + w, y + h, 0xFF403830, 0xFF2C2724);
        g.fill(x + 10, y + h - 14, x + w - 10, y + h - 12, 0xFF5B4D3B);
        int cx = x + w / 2;
        int base = y + h - 14;
        float s = h / 2.4f;
        // silhouette: head and body
        g.fill(cx - 4, base - (int) (s * 1.8f), cx + 4, base - (int) (s * 1.8f) + 8, 0xFF8C7A63);
        g.fill(cx - 5, base - (int) (s * 1.8f) + 8, cx + 5, base - (int) (s * .75f), 0xFF6F7F8F);
        g.fill(cx - 5, base - (int) (s * .75f), cx + 5, base, 0xFF4D5565);
        var m = def.motion();
        int frames = Math.max(1, def.frames());
        int frame = (int) (t * def.fps() / 20) % frames;
        for (int i = 0; i < m.count(); i++) {
            double[] o = AuraMath.offset(m, i, t, 0, 1.8);
            if (m.preset() == EffectDef.Preset.TRAIL) {
                double life = ((i + 1.0) / m.count() + t * 0.02 * m.speed() / 100) % 1.0;
                o = new double[]{-life * 1.6, .15 + Math.sin(life * 6 + i) * .1, 0};
            }
            double depth = 1 + o[2] * .12;
            int px = cx + (int) (o[0] * s * 1.2);
            int py = base - (int) (o[1] * s) + (int) (o[2] * s * .2);
            int size = Math.max(4, (int) (11 * m.size() / 100.0 * depth));
            if (px - size / 2 < x || px + size / 2 > x + w || py - size / 2 < y || py + size / 2 > y + h) continue;
            if (tex != null && def.kind() == EffectDef.Kind.TEXTURE) {
                g.blit(tex, px - size / 2, py - size / 2, px + size / 2, py + size / 2, 0f, 1f, frame / (float) frames, (frame + 1) / (float) frames);
            } else {
                int rgb = def.rgb() >= 0 ? def.rgb() : 0xFFD866;
                g.fill(px - 1, py - 1, px + 2, py + 2, 0xFF000000 | rgb);
                g.fill(px, py - 2, px + 1, py + 3, 0xA0000000 | rgb);
            }
        }
    }

    /** Shop icon "minihub_quests:effect/hash/frames/fps": animated sprite. Returns false for any other icon. */
    static boolean icon(GuiGraphicsExtractor g, String icon, int x, int y, int size) {
        if (icon == null || !icon.startsWith("minihub_quests:effect/")) return false;
        String[] part = icon.substring("minihub_quests:effect/".length()).split("/");
        if (part.length < 3) return false;
        var tex = EffectClient.texture(part[0]);
        g.fill(x, y, x + size, y + size, 0xFF2C2724);
        if (tex == null) return true;
        try {
            int frames = Math.max(1, Integer.parseInt(part[1]));
            int fps = Math.max(1, Integer.parseInt(part[2]));
            int f = (int) (now() * fps / 20) % frames;
            g.blit(tex, x, y, x + size, y + size, 0f, 1f, f / (float) frames, (f + 1) / (float) frames);
        } catch (NumberFormatException ignored) { }
        return true;
    }
}
