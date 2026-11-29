package com.aeroseira.cbcstratagems.stratagem;

import java.util.SplittableRandom;

/** Distances in blocks and elapsed game ticks from the impact packet's emission. */
public final class StrikeWaveMath {
    public static final double SUSTAINED_RANGE_PER_RING = 1.22;
    public static final double SOUND_SPEED = 17.15;

    private StrikeWaveMath() {}

    /** First draws of the plume RNG. Keep their order identical for previews and seeded impacts. */
    public record Variation(double width, double height, int duration, double ringScale) {
        public static Variation sample(StrikeImpactVfxPreset preset, SplittableRandom random) {
            double low = preset.nuclear() ? .91 : .86;
            double high = preset.nuclear() ? 1.11 : 1.15;
            return new Variation(random.nextDouble(low, high), random.nextDouble(low, high),
                    random.nextInt((int) Math.ceil(.90 * preset.duration), (int) Math.floor(1.12 * preset.duration) + 1),
                    random.nextDouble(.92, 1.08));
        }

        public double groundRing(StrikeImpactVfxPreset preset, double scale) {
            return preset.ring * ringScale * scale;
        }

        public double shockRange(StrikeImpactVfxPreset preset, double scale) {
            return (preset == StrikeImpactVfxPreset.FUSION ? 200 : 145) * ringScale * scale;
        }

        public double fragileRange(StrikeImpactVfxPreset preset, double scale) {
            return StrikeWaveMath.fragileRange(preset, groundRing(preset, scale));
        }
    }

    public static double fragileRange(StrikeImpactVfxPreset preset, double groundRing) {
        return groundRing / preset.ring * (preset == StrikeImpactVfxPreset.FUSION ? 245 : 180);
    }

    public static double machExcess(StrikeImpactVfxPreset preset) {
        return preset == StrikeImpactVfxPreset.FUSION ? 1.35 : 1.0;
    }

    public static double sonicTick(double shockRange, double machExcess) {
        return shockRange / (SOUND_SPEED * (1 + machExcess / 3));
    }

    public static double shockRadius(double tick, double shockRange, double machExcess) {
        if (tick <= 0) return 0;
        double sonic = sonicTick(shockRange, machExcess);
        if (tick >= sonic) return shockRange + SOUND_SPEED * (tick - sonic);
        double u = tick / sonic;
        return SOUND_SPEED * tick * (1 + machExcess * (1 - u + u*u/3));
    }

    public static double smooth(double t) {
        double u = Math.clamp(t, 0, 1);
        return u * u * (3 - 2 * u);
    }

    public static double easeOut(double t) {
        double rest = 1 - Math.clamp(t, 0, 1);
        return 1 - rest * rest;
    }

    public static double dustFront(double tick, double groundRing, double waveTicks) {
        return groundRing * (.25 * easeOut(tick / 26) + .75 * easeOut(tick / waveTicks));
    }

    public static double nuclearWaveTicks(int duration) {
        return duration * .23;
    }

    public static double nuclearDustFront(double tick, double groundRing, double waveTicks) {
        return groundRing * (.40 * easeOut(tick / 14) + .60 * easeOut(tick / waveTicks));
    }

    public static double sustainedRadius(double tick, double sustainedRange, double groundRing, double waveTicks) {
        return sustainedRadius(nuclearDustFront(tick, groundRing, waveTicks), sustainedRange);
    }

    public static double sustainedRadius(double dustFront, double sustainedRange) {
        return Math.min(sustainedRange, 1.80 * dustFront);
    }

    public static double sustainedVerticalReach(double u, double innerHeight) {
        return 1 + (innerHeight - 1) * sustainedPower(u);
    }

    public static double sustainedPower(double u) {
        // The former rim (u=.75) still carries a strong blast. Fade through the extension.
        double fringe = 1 - smooth((u - .75) / .25);
        return (1 - .52 * smooth(u / .75)) * fringe;
    }
}
