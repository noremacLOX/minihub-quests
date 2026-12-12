package dev.minihub.questshud;

import dev.minihub.questwire.EffectDef;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;

/** Keeps the particles of every visible aura alive; the aura never ends while the wearer stays in range. */
final class AuraManager {
    static final int MAX_AURAS = 8;
    static final int HISTORY = 40;

    static final class Aura {
        final int entityId;
        final String effectId;
        EffectDef def;
        final List<AuraParticle> parts = new ArrayList<>();
        final ArrayDeque<double[]> history = new ArrayDeque<>();
        boolean dead;

        Aura(int entityId, EffectDef def) {
            this.entityId = entityId;
            this.effectId = def.id();
            this.def = def;
        }

        void kill() {
            dead = true;
            for (var p : parts) p.remove();
            parts.clear();
        }
    }

    private static final Map<Integer, Aura> AURAS = new HashMap<>();

    private AuraManager() {}

    static void set(int entityId, String effectId) {
        var old = AURAS.get(entityId);
        var def = effectId.isEmpty() ? null : EffectClient.def(effectId);
        if (def == null || def.kind() != EffectDef.Kind.TEXTURE) {
            if (old != null) { old.kill(); AURAS.remove(entityId); }
            return;
        }
        if (old != null && old.effectId.equals(effectId)) { old.def = def; return; }
        if (old != null) old.kill();
        AURAS.put(entityId, new Aura(entityId, def));
    }

    /** The manifest changed: pick up new definitions, rebuild auras whose effect changed or disappeared. */
    static void refresh() {
        for (var aura : List.copyOf(AURAS.values())) {
            var def = EffectClient.def(aura.effectId);
            if (def == null) { aura.kill(); AURAS.remove(aura.entityId); }
            else if (def.rev() != aura.def.rev()) { aura.kill(); AURAS.put(aura.entityId, new Aura(aura.entityId, def)); }
        }
    }

    static void clear() {
        for (var aura : AURAS.values()) aura.kill();
        AURAS.clear();
    }

    static int count() { return AURAS.size(); }

    static void tick(Minecraft mc) {
        var level = mc.level;
        if (level == null || mc.player == null) { if (!AURAS.isEmpty()) clear(); return; }
        var list = new ArrayList<Aura>();
        for (var aura : List.copyOf(AURAS.values())) {
            var entity = level.getEntity(aura.entityId);
            if (entity == null) { aura.kill(); AURAS.remove(aura.entityId); continue; }
            aura.history.addFirst(new double[]{entity.getX(), entity.getY(), entity.getZ()});
            while (aura.history.size() > HISTORY) aura.history.removeLast();
            list.add(aura);
        }
        list.sort((a, b) -> Double.compare(dist(mc, a), dist(mc, b)));
        for (int i = 0; i < list.size(); i++) {
            var aura = list.get(i);
            aura.parts.removeIf(p -> !p.isAlive());
            if (i >= MAX_AURAS) { aura.kill(); aura.dead = false; continue; }
            var texture = EffectClient.texture(aura.def.hash());
            if (texture == null) continue;
            var entity = level.getEntity(aura.entityId);
            while (aura.parts.size() < aura.def.motion().count()) {
                var p = new AuraParticle(level, entity.getX(), entity.getY(), entity.getZ(), aura, aura.parts.size(), texture);
                aura.parts.add(p);
                mc.particleEngine.add(p);
            }
            while (aura.parts.size() > aura.def.motion().count()) aura.parts.removeLast().remove();
        }
    }

    private static double dist(Minecraft mc, Aura aura) {
        var e = mc.level.getEntity(aura.entityId);
        return e == null ? Double.MAX_VALUE : e.distanceToSqr(mc.player);
    }
}
