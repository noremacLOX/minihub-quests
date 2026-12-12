package dev.minihub.questshud;

import dev.minihub.questwire.AuraMath;
import dev.minihub.questwire.EffectDef;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.resources.Identifier;

/** One quad of an aura, textured from a dynamic texture instead of the particle atlas. */
final class AuraParticle extends SingleQuadParticle {
    private static final Map<Identifier, Layer> LAYERS = new HashMap<>();

    private final AuraManager.Aura aura;
    private final int index;
    private final Layer layer;

    AuraParticle(ClientLevel level, double x, double y, double z, AuraManager.Aura aura, int index, Identifier texture) {
        super(level, x, y, z, null);
        this.aura = aura;
        this.index = index;
        this.layer = LAYERS.computeIfAbsent(texture, id -> new Layer(true, id, Layer.TRANSLUCENT.pipeline()));
        this.lifetime = Integer.MAX_VALUE;
        this.hasPhysics = false;
        this.gravity = 0;
        this.friction = 1;
        this.xd = 0;
        this.yd = 0;
        this.zd = 0;
        this.alpha = 0;
        place();
    }

    private void place() {
        var level = Minecraft.getInstance().level;
        var entity = level == null ? null : level.getEntity(aura.entityId);
        if (entity == null) return;
        var def = aura.def;
        var m = def.motion();
        double px;
        double py;
        double pz;
        if (m.preset() == EffectDef.Preset.TRAIL) {
            int steps = Math.max(1, aura.history.size());
            int pick = Math.min(steps - 1, (int) ((double) (index + 1) / m.count() * Math.min(steps, 30) * Math.max(.3, m.speed() / 100.0)));
            double[] h = aura.history.stream().skip(pick).findFirst().orElse(new double[]{entity.getX(), entity.getY(), entity.getZ()});
            double w = AuraMath.hash(index * 7 + 3) - .5;
            px = h[0] + w * .25 * m.spread() / 100;
            py = h[1] + .15 + m.height() / 100.0 + (AuraMath.hash(index) - .5) * .3 * m.spread() / 100;
            pz = h[2] + (AuraMath.hash(index * 5 + 1) - .5) * .25 * m.spread() / 100;
        } else {
            double[] o = AuraMath.offset(m, index, age, entity instanceof net.minecraft.world.entity.LivingEntity living ? living.yBodyRot : entity.getYRot(), entity.getBbHeight());
            px = entity.getX() + o[0];
            py = entity.getY() + o[1];
            pz = entity.getZ() + o[2];
        }
        setPos(px, py, pz);
        this.quadSize = .12f * m.size() / 100f;
        float a = 1f;
        if (m.fade()) a = Math.min(1f, Math.min(age / 8f, 1f)) * (m.preset() == EffectDef.Preset.TRAIL ? 1f - (float) index / (m.count() + 1) * .7f : 1f);
        var camera = Minecraft.getInstance().gameRenderer.mainCamera();
        double d = camera.position().distanceTo(new net.minecraft.world.phys.Vec3(px, py, pz));
        if (d < .9) a *= (float) Math.max(0, (d - .25) / .65);
        this.alpha = a;
    }

    @Override
    public void tick() {
        this.xo = x;
        this.yo = y;
        this.zo = z;
        this.age++;
        if (aura.dead) { remove(); return; }
        place();
    }

    private int frame() {
        var def = aura.def;
        return def.frames() <= 1 ? 0 : (age * def.fps() / 20) % def.frames();
    }

    @Override protected float getU0() { return 0; }
    @Override protected float getU1() { return 1; }
    @Override protected float getV0() { return frame() / (float) aura.def.frames(); }
    @Override protected float getV1() { return (frame() + 1) / (float) aura.def.frames(); }

    @Override
    protected int getLightCoords(float partial) {
        return aura.def.motion().glow() ? 0xF000F0 : super.getLightCoords(partial);
    }

    @Override protected Layer getLayer() { return layer; }

    @Override public ParticleRenderType getGroup() { return ParticleRenderType.SINGLE_QUADS; }
}
