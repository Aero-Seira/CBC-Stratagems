package com.aeroseira.cbcstratagems.destruction;

import com.aeroseira.cbcstratagems.stratagem.StrikeImpactVfxPreset;
import com.aeroseira.cbcstratagems.stratagem.StrikeWaveMath;
import it.unimi.dsi.fastutil.HashCommon;
import java.util.SplittableRandom;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.synth.ImprovedNoise;

/** All distances are Minecraft blocks. Arrival tables use the same integer game clock as the plume. */
final class CraterProfile {
    static final double RANGE_PER_RING = StrikeWaveMath.SUSTAINED_RANGE_PER_RING;
    final double core, couplingRadius, range, sustainedRange, strongRange, timberRange, soilRange, depth, shoulder, phase, harmonic;
    final double powerMultiplier;
    private final double soilScour;
    private final double[] front;
    private final ImprovedNoise timberNoise, pitNoise;
    private final long seed;

    CraterProfile(boolean fusion, double scale, double ring, double waveTicks, long seed) {
        this(fusion, scale, ring, waveTicks, seed, 1.0);
    }

    CraterProfile(boolean fusion, double scale, double ring, double waveTicks, long seed, double powerMultiplier) {
        this.seed = seed;
        this.powerMultiplier = powerMultiplier;
        core = coreRadius(fusion, scale);
        couplingRadius = (fusion ? 62 : 46) * scale;
        depth = (fusion ? 46 : 34) * scale * powerMultiplier;
        shoulder = (fusion ? 16.5 : 13) * scale * powerMultiplier;
        sustainedRange = ring * RANGE_PER_RING;
        strongRange = .65 * sustainedRange;
        double fragileRange = StrikeWaveMath.fragileRange(fusion ? StrikeImpactVfxPreset.FUSION : StrikeImpactVfxPreset.FISSION, ring);
        timberRange = strongRange + .60 * (fragileRange - strongRange);
        soilRange = strongRange + .32 * (timberRange - strongRange);
        soilScour = Math.min(3, (fusion ? 2.6 : 2.2) * powerMultiplier);
        range = Math.max(sustainedRange, timberRange);
        var random = new SplittableRandom(seed);
        phase = random.nextDouble(2 * Math.PI);
        harmonic = random.nextDouble(2 * Math.PI);
        timberNoise = new ImprovedNoise(RandomSource.create(seed));
        pitNoise = new ImprovedNoise(RandomSource.create(random.nextLong()));
        front = new double[(int) Math.ceil(waveTicks) + 2];
        for (int t = 0; t < front.length; t++) front[t] = StrikeWaveMath.sustainedRadius(t, range, ring, waveTicks);
    }

    static double coreRadius(boolean fusion, double scale) {
        return (fusion ? 76 : 56) * scale;
    }

    static double smooth(double t) {
        double u = Math.clamp(t, 0, 1);
        return u * u * u * (10 + u * (-15 + 6 * u));
    }

    double transmissionAllowance(double sustainedPower) {
        return depth * (.40 + 1.35 * sustainedPower);
    }

    boolean fringeContact(double distance, int x, int z) {
        double u = distance / range;
        if (u <= .90) return true;
        long patch = net.minecraft.util.Mth.getSeed(x >> 2, 0, z >> 2) ^ Double.doubleToLongBits(phase);
        patch = (patch ^ (patch >>> 30)) * 0xbf58476d1ce4e5b9L;
        return (patch >>> 11) * 0x1.0p-53 < 1 - smooth((u - .90) / .10);
    }

    double radius(double dx, double dz) {
        double distance = Math.hypot(dx, dz);
        if (distance >= strongRange) return distance;
        double a = Math.atan2(dz, dx);
        double variation = .035 * Math.sin(3 * a + phase) + .018 * Math.cos(5 * a + harmonic);
        return distance / (1 + shoulderWeight(distance) * variation);
    }

    double frontAt(int age) {
        return front[Math.clamp(age, 0, front.length - 1)];
    }

    int arrival(double r) {
        int lo = 0, hi = front.length - 1;
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (front[mid] < Math.min(r, range)) lo = mid + 1;
            else hi = mid;
        }
        return lo;
    }

    double groundContact(double couplingHeight) {
        // A surface above ignition intersects the blast plane. Only a gap below it attenuates contact.
        return 1 - smooth(-couplingHeight / couplingRadius);
    }

    double shoulderWeight(double r) {
        return 1 - smooth((r - core) / (strongRange - core));
    }

    // Sample once per column. Adjacent trunks share a continuous eight-block noise field.
    double timberPatch(double dx, double dz) {
        return Math.clamp(2 * timberNoise.noise(dx / 8, 0, dz / 8), -1, 1);
    }

    double soilPitting(int x, int z, double dx, double dz, double timberPatch) {
        double pocket = Math.clamp(2 * pitNoise.noise(dx / 2.8, 0, dz / 2.8), -1, 1);
        long hash = HashCommon.murmurHash3(seed ^ ChunkPos.asLong(x, z));
        double jitter = (hash >>> 11) * 0x1.0p-52 - 1;
        return .45 * timberPatch + .35 * pocket + .20 * jitter;
    }

    double structuralResistance(double distance, double power, double patch, int heightAboveBed) {
        if (distance < strongRange) {
            double inner = 1 - smooth((distance / strongRange - .86) / .14);
            return (6 + (56 * power - 6) * inner) * powerMultiplier;
        }
        double u = (distance - strongRange) / (timberRange - strongRange);
        // Upper logs stay exposed farther out, leaving a rooted stump when only the crown breaks.
        double logEdge = .80 + .115 * patch + .08 * (2 * StrikeWaveMath.smooth((heightAboveBed - 1) / 10.) - 1);
        double masonry = 4 * (1 - smooth(u / logEdge));
        double timber = 2 * (1 - smooth((u - logEdge) / (1 - logEdge)));
        return (masonry + timber) * powerMultiplier;
    }

    double depth(double r, double couplingHeight) {
        return ((depth - shoulder) * (1 - smooth(r / core))
                + shoulder * (.70 * (1 - smooth(r / sustainedRange)) + .30) * shoulderWeight(r))
                * groundContact(couplingHeight);
    }

    double soilDepth(double r, double couplingHeight, double pitting) {
        if (r >= soilRange) return 0;
        double contact = groundContact(couplingHeight);
        if (r < strongRange) return depth(r, couplingHeight) + soilScour * contact * (1 - shoulderWeight(r));
        double u = (r - strongRange) / (soilRange - strongRange);
        // Blend out of the shoulder, then let pockets shift the rim and deepen its local cut.
        double relief = smooth(u / .20) * pitting;
        double localRadius = u - .62 * relief;
        double cut = soilScour * (1 - smooth(localRadius)) * (1 + (1 - u) * relief);
        // The last pockets become too shallow to strip a block as they reach the soil sphere.
        return Math.min(3, cut) * (1 - smooth((u - .92) / .08)) * contact;
    }

    double structureHeight(double r) {
        double taper = 1 - smooth((r - core) / (sustainedRange - core));
        return sustainedRange / .75 * Math.sqrt(Math.max(0, 1 - r * r / (sustainedRange * sustainedRange))) * taper;
    }
}
