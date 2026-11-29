package com.aeroseira.cbcstratagems.client.vfx;

import static com.aeroseira.cbcstratagems.stratagem.StrikeWaveMath.smooth;

/** Advance on a granted birth so reduced particle settings still sample every ground layer. */
final class GroundSmoke {
    enum Layer { COLUMN, BASE, SKIRT }
    record Sample(Layer layer, double height) {}

    private int births, lower, upper;
    private double remainder;

    static double supportWeight(double height) {
        return 1 - smooth(height / .50);
    }

    static double persistence(double ageFraction) {
        return 1 - smooth((ageFraction - .48) / .47);
    }

    int quota(int age, int duration, double lod, int quality, double groundWeight) {
        if (age < 3 || groundWeight == 0) return 0;
        // Preserve the surface minimum at low LOD. Fractional airburst births accrue over time.
        double demand = Math.ceil(6 * persistence((double) age / duration) * lod / quality) * groundWeight + remainder;
        int count = (int) demand;
        remainder = demand - count;
        return count;
    }

    Sample next(double jitter) {
        return switch (births++ % 6) {
            case 1 -> new Sample(Layer.BASE, 0);
            case 3 -> new Sample(Layer.SKIRT, 0);
            case 2 -> new Sample(Layer.COLUMN, .35 + .65 * (((upper++ * 5) % 8 + jitter) / 8));
            default -> new Sample(Layer.COLUMN, .35 * (((lower++ * 3) % 8 + jitter) / 8));
        };
    }
}
