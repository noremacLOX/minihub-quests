package dev.minihub.questwire;

/** Where aura particle i sits around its wearer at a given time; shared by the client aura and the server vanilla burst. */
public final class AuraMath {
    private AuraMath() {}

    /** Offset in blocks relative to the wearer's feet. time is in ticks (fractional). yawDeg is the body yaw. */
    public static double[] offset(EffectDef.Motion m, int i, double time, double yawDeg, double bbHeight) {
        double sp = m.speed() / 100.0;
        double spread = m.spread() / 100.0;
        double h = m.height() / 100.0;
        int n = Math.max(1, m.count());
        double phase = (double) i / n;
        double yaw = Math.toRadians(yawDeg);
        double seed = hash(i);
        return switch (m.preset()) {
            case FEET -> {
                double a = (seed * 6.2831 + time * 0.03 * sp * (i % 2 == 0 ? 1 : -1));
                double r = (0.15 + 0.45 * frac(seed * 7.3 + 0.0)) * spread;
                double bob = Math.sin(time * 0.12 * sp + seed * 9) * 0.04;
                yield new double[]{Math.cos(a) * r, 0.08 + h + bob + 0.1 * frac(time * 0.02 * sp + seed), Math.sin(a) * r};
            }
            case RING -> {
                double a = (phase + time * 0.025 * sp) * Math.PI * 2;
                double r = 0.7 * spread;
                yield new double[]{Math.cos(a) * r, bbHeight * 0.55 + h + Math.sin(a * 2) * 0.05, Math.sin(a) * r};
            }
            case HALO -> {
                double a = (phase + time * 0.03 * sp) * Math.PI * 2;
                double r = 0.38 * spread;
                yield new double[]{Math.cos(a) * r, bbHeight + 0.25 + h + Math.sin(time * 0.1 * sp + i) * 0.03, Math.sin(a) * r};
            }
            case TRAIL -> new double[]{0, 0, 0}; // positions come from the wearer's recent path, see client AuraState
            case BEHIND -> {
                double life = frac(time * 0.02 * sp + phase);
                double back = 0.45 + life * 0.9 * spread;
                double side = (seed - 0.5) * 0.7 * spread;
                double cx = Math.sin(yaw) * back + Math.cos(yaw) * side;
                double cz = -Math.cos(yaw) * back + Math.sin(yaw) * side;
                yield new double[]{cx, bbHeight * 0.6 + h + life * 0.5, cz};
            }
            case SWARM -> {
                double t = time * 0.04 * sp;
                double r = (0.5 + 0.5 * Math.sin(t * 1.3 + seed * 12)) * 0.9 * spread + 0.25;
                double a = t * (1 + seed) + seed * 20;
                yield new double[]{Math.cos(a) * r, bbHeight * (0.3 + 0.6 * frac(seed * 3.7)) + h + Math.sin(t * 2 + seed * 8) * 0.25,
                    Math.sin(a * 1.1) * r};
            }
        };
    }

    public static double hash(int i) {
        double x = Math.sin(i * 12.9898 + 78.233) * 43758.5453;
        return x - Math.floor(x);
    }

    private static double frac(double v) { return v - Math.floor(v); }
}
