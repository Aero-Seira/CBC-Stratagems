package com.aeroseira.cbcstratagems.client.vfx;

import com.aeroseira.cbcstratagems.stratagem.StrikeImpactVfxPreset;
import com.aeroseira.cbcstratagems.stratagem.StrikeWaveMath;
import java.util.Arrays;
import java.util.Comparator;
import java.util.SplittableRandom;

/** Sampled once at impact so every layer of a strike shares a silhouette and palette. */
final class ImpactVariation {
    private static final double TAU = 2 * Math.PI;
    final StrikeWaveMath.Variation dimensions;
    final int duration;
    final double widthScale, heightScale, durationScale, ringScale, burnScale;
    final double leanX, leanZ, lobePhase, scallopPhase;
    final int swirl, lobes;
    static final double GOLDEN_ANGLE = Math.PI * (3 - Math.sqrt(5));
    enum Role { LANDING, OUTWARD, LOFTED, STEEP }
    record TrailSlot(Role role, int loftedLaunch, int landingRank, int landingCount) {
        double nuclearHangTime(StrikeImpactVfxPreset preset, double jitter) {
            // One clod per flight-time band, so a single strike includes both short and long arcs.
            double fraction = (landingRank + jitter) / landingCount;
            return preset == StrikeImpactVfxPreset.FUSION ? 210 + 108 * fraction : 168 + 90 * fraction;
        }
    }
    final int trailPoolSize;
    final double fanElevation, fanSpread;
    record Ray(double angle, double length, double width, double alpha, double drift) {}
    final Ray[] rays;
    record BurstRay(double dx, double dy, double length, double width, double alpha) {}
    final BurstRay[] burstRays;
    final float grainX, grainY, glintRed, glintBlue;
    final float blastPitch, plasmaPitch;
    private final float red, green, blue;

    ImpactVariation(StrikeImpactVfxPreset preset, SplittableRandom random) {
        dimensions = StrikeWaveMath.Variation.sample(preset, random);
        widthScale = dimensions.width();
        heightScale = dimensions.height();
        duration = dimensions.duration();
        durationScale = (double) duration / preset.duration;
        ringScale = dimensions.ringScale();
        burnScale = random.nextDouble(.92, 1.08);

        double direction = random.nextDouble(TAU);
        double lean = random.nextDouble(.025, .10); // Horizontal displacement per block of rise.
        leanX = lean * Math.cos(direction);
        leanZ = lean * Math.sin(direction);
        swirl = random.nextBoolean() ? 1 : -1;
        lobes = random.nextInt(4, 7);
        lobePhase = random.nextDouble(TAU);
        scallopPhase = random.nextDouble(TAU);

        trailPoolSize = switch (preset) {
            case CLUSTER, AIRBURST, RAILCANNON -> throw new IllegalArgumentException("Tactical impact in plume renderer");
            case HEAVY, SUPER_HEAVY -> random.nextInt(4);
            case FISSION -> random.nextInt(20, 27);
            case FUSION -> random.nextInt(25, 33);
        };
        fanElevation = random.nextDouble(-.075, .075);
        fanSpread = random.nextDouble(.86, 1.14);

        rays = new Ray[(preset.nuclear() ? 4 : 2) + random.nextInt(3)];
        // Sample independently of the plume. Nearby angles can overlap into a single glint.
        var optics = random.split();
        for (int i = 0; i < rays.length; i++) {
            rays[i] = new Ray(optics.nextDouble(TAU), optics.nextDouble(.95, 1.50),
                    optics.nextDouble(.32, .52), optics.nextDouble(.12, .26),
                    optics.nextDouble(-.0012, .0012));
        }
        burstRays = new BurstRay[preset.nuclear() ? optics.nextInt(7, 12) : optics.nextInt(5, 9)];
        // One long slash and one stub anchor the range. Every bearing is an independent draw.
        for (int i = 0; i < burstRays.length; i++) {
            double angle = optics.nextDouble(TAU);
            double length = switch (i) {
                case 0 -> optics.nextDouble(2.15, 2.65);
                case 1 -> optics.nextDouble(.55, .90);
                default -> .68 + 1.88 * Math.pow(optics.nextDouble(), 1.7);
            };
            burstRays[i] = new BurstRay(Math.cos(angle), Math.sin(angle), length,
                    optics.nextDouble(.065, .17), optics.nextDouble(.62, 1));
        }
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
            case CLUSTER, AIRBURST, RAILCANNON -> throw new IllegalArgumentException("Tactical impact in plume renderer");
            case HEAVY -> .09;
            case SUPER_HEAVY -> .07;
            case FISSION, FUSION -> .05;
        };
        blastPitch = (float) random.nextDouble(1 - detune, 1 + detune);
        plasmaPitch = (float) random.nextDouble(.94, 1.06);
    }

    // Ground contact becomes available after variation sampling, when the plume constructs its trails.
    TrailSlot[] allocateTrails(StrikeImpactVfxPreset preset, double fireballCoupling, SplittableRandom random) {
        int count = (int) Math.round(trailPoolSize * Math.max(0, (fireballCoupling - .05) / .95));
        if (count == 0) return new TrailSlot[0];

        Role[] roles = Role.values();
        int[] counts = new int[roles.length];
        if (!preset.nuclear()) {
            splitEvenly(counts, count, random, Role.LANDING, Role.OUTWARD, Role.STEEP);
        } else {
            int steep = (int) Math.round(count * random.nextDouble(.18, .26));
            splitEvenly(counts, count - steep, random, Role.LANDING, Role.OUTWARD, Role.LOFTED);
            // Keep the original shares, including which role receives a rounding remainder.
            counts[Role.OUTWARD.ordinal()] = 0;
            count = counts[Role.LANDING.ordinal()] + counts[Role.LOFTED.ordinal()];
            if (count == 0) return new TrailSlot[0];
        }
        TrailSlot[] slots = new TrailSlot[count];

        // Interleave in bearing order. Golden-angle construction indices are not angular neighbors.
        Integer[] bearings = new Integer[count];
        Arrays.setAll(bearings, i -> i);
        Arrays.sort(bearings, Comparator.comparingDouble(i -> (i * GOLDEN_ANGLE) % TAU));
        int rotation = random.nextInt(count);
        int[] credit = new int[roles.length];
        int loftedRank = 0;
        int landingRank = 0;
        for (int i = 0; i < count; i++) {
            int next = 0;
            for (int j = 0; j < roles.length; j++) {
                credit[j] += counts[j];
                if (credit[j] > credit[next]) next = j;
            }
            credit[next] -= count;
            int launch = 0;
            if (roles[next] == Role.LOFTED) {
                // One launch per time band, with a tick between adjacent bands.
                boolean fusion = preset == StrikeImpactVfxPreset.FUSION;
                int start = fusion ? 18 : 16;
                int window = fusion ? 53 : 41;
                int low = start + loftedRank * window / counts[next];
                int end = start + (++loftedRank) * window / counts[next];
                launch = random.nextInt(low, loftedRank == counts[next] ? end : end - 1);
            }
            int rank = roles[next] == Role.LANDING ? landingRank++ : -1;
            slots[bearings[(i + rotation) % count]] =
                    new TrailSlot(roles[next], launch, rank, counts[Role.LANDING.ordinal()]);
        }
        return slots;
    }

    private static void splitEvenly(int[] counts, int pool, SplittableRandom random, Role... roles) {
        int offset = random.nextInt(roles.length);
        for (int i = 0; i < roles.length; i++) {
            Role role = roles[(i + offset) % roles.length];
            counts[role.ordinal()] = pool / roles.length + (i < pool % roles.length ? 1 : 0);
        }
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
