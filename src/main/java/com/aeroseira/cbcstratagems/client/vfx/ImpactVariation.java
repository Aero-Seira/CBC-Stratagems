package com.aeroseira.cbcstratagems.client.vfx;

import com.aeroseira.cbcstratagems.stratagem.StrikeImpactVfxPreset;
import java.util.SplittableRandom;

/** Sampled once at impact so every layer of a strike shares a silhouette and palette. */
final class ImpactVariation {
    private static final double TAU = 2 * Math.PI;
    final int duration;
    final double widthScale, heightScale, durationScale, ringScale, burnScale;
    final double leanX, leanZ, lobePhase, scallopPhase;
    final int swirl, lobes;
    final int trailCount, landingCount, landingOffset;
    final double fanElevation, fanSpread;
    final int rayCount, spin;
    final double rayPhase;
    final float grainX, grainY, glintRed, glintBlue;
    final float blastPitch, plasmaPitch;
    private final float red, green, blue;

    ImpactVariation(StrikeImpactVfxPreset preset, SplittableRandom random) {
        double low = preset.nuclear() ? .91 : .86;
        double high = preset.nuclear() ? 1.11 : 1.15;
        widthScale = random.nextDouble(low, high);
        heightScale = random.nextDouble(low, high);
        duration = random.nextInt((int) Math.ceil(.90 * preset.duration), (int) Math.floor(1.12 * preset.duration) + 1);
        durationScale = (double) duration / preset.duration;
        ringScale = random.nextDouble(.92, 1.08);
        burnScale = random.nextDouble(.92, 1.08);

        double direction = random.nextDouble(TAU);
        double lean = random.nextDouble(.025, .10); // Horizontal displacement per block of rise.
        leanX = lean * Math.cos(direction);
        leanZ = lean * Math.sin(direction);
        swirl = random.nextBoolean() ? 1 : -1;
        lobes = random.nextInt(4, 7);
        lobePhase = random.nextDouble(TAU);
        scallopPhase = random.nextDouble(TAU);

        trailCount = switch (preset) {
            case HEAVY -> random.nextInt(4, 10);
            case SUPER_HEAVY -> random.nextInt(5, 12);
            case FISSION -> random.nextInt(10, 19);
            case FUSION -> random.nextInt(13, 23);
        };
        int minLanding = (15 * trailCount + 99) / 100;
        int maxLanding = 30 * trailCount / 100;
        landingCount = random.nextInt(minLanding, maxLanding + 1);
        landingOffset = random.nextInt(trailCount);
        fanElevation = random.nextDouble(-.075, .075);
        fanSpread = random.nextDouble(.86, 1.14);

        int rayPairs = switch (preset) {
            case HEAVY -> 3;
            case SUPER_HEAVY -> 4;
            case FISSION -> 8;
            case FUSION -> 10;
        };
        rayCount = 2 * (rayPairs + random.nextInt(-1, 2));
        rayPhase = random.nextDouble(TAU);
        spin = random.nextBoolean() ? 1 : -1;
        grainX = random.nextInt(4096);
        grainY = random.nextInt(4096);

        float shade = (float) random.nextDouble(.95, 1.05);
        float warmth = (float) random.nextDouble(-.04, .04);
        red = shade + warmth;
        green = shade;
        blue = shade - warmth;
        glintRed = Math.min(1f, 1f + warmth);
        glintBlue = Math.min(1f, 1f - warmth);
        double detune = switch (preset) {
            case HEAVY -> .09;
            case SUPER_HEAVY -> .07;
            case FISSION, FUSION -> .05;
        };
        blastPitch = (float) random.nextDouble(1 - detune, 1 + detune);
        plasmaPitch = (float) random.nextDouble(.94, 1.06);
    }

    // Evenly space the sampled landing clods around the fan, with a per-strike offset.
    boolean landingTrail(int index) {
        return (index * landingCount + landingOffset) % trailCount < landingCount;
    }

    // Closed harmonics keep the silhouette continuous around the full circumference.
    double scallop(double angle, int age) {
        double a = angle + swirl * age * .006;
        return .52 * Math.sin(lobes * a + lobePhase)
                + .32 * Math.cos((lobes - 2) * a + scallopPhase)
                + .16 * Math.sin((lobes + 4) * a - lobePhase);
    }

    void tint(ImpactParticle particle, float r, float g, float b) {
        particle.setColor(Math.min(1, red * r), Math.min(1, green * g), Math.min(1, blue * b));
    }
}
