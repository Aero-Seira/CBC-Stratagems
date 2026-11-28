package com.aeroseira.cbcstratagems.client.vfx;

import com.aeroseira.cbcstratagems.stratagem.StrikeImpactVfxPreset;
import java.util.Arrays;
import java.util.Comparator;
import java.util.SplittableRandom;

/** Sampled once at impact so every layer of a strike shares a silhouette and palette. */
final class ImpactVariation {
    private static final double TAU = 2 * Math.PI;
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
    final int trailCount;
    private TrailSlot[] trailSlots;
    final double fanElevation, fanSpread;
    record Ray(double angle, double length, double width, double alpha, double drift) {}
    final Ray[] rays;
    record BurstRay(double dx, double dy, double length, double width, double alpha) {}
    final BurstRay[] burstRays;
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
            case HEAVY -> random.nextInt(6, 9);
            case SUPER_HEAVY -> random.nextInt(7, 10);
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
            case HEAVY -> .09;
            case SUPER_HEAVY -> .07;
            case FISSION, FUSION -> .05;
        };
        blastPitch = (float) random.nextDouble(1 - detune, 1 + detune);
        plasmaPitch = (float) random.nextDouble(.94, 1.06);
    }

    // Ground contact becomes available after variation sampling, when the plume constructs its trails.
    TrailSlot trailSlot(int index, StrikeImpactVfxPreset preset, boolean grounded, SplittableRandom random) {
        if (trailSlots == null) trailSlots = allocateTrails(preset, grounded, random);
        return trailSlots[index];
    }

    private TrailSlot[] allocateTrails(StrikeImpactVfxPreset preset, boolean grounded, SplittableRandom random) {
        Role[] roles = Role.values();
        int[] counts = new int[roles.length];
        if (preset == StrikeImpactVfxPreset.HEAVY) {
            if (grounded) splitEvenly(counts, trailCount, random, Role.LANDING, Role.OUTWARD, Role.STEEP);
            else splitEvenly(counts, trailCount, random, Role.OUTWARD, Role.STEEP);
        } else if (grounded) {
            int steep = (int) Math.round(trailCount * random.nextDouble(.18, .26));
            counts[Role.STEEP.ordinal()] = steep;
            splitEvenly(counts, trailCount - steep, random, Role.LANDING, Role.OUTWARD, Role.LOFTED);
        } else {
            int steep = (int) (trailCount * .30 + random.nextDouble());
            counts[Role.STEEP.ordinal()] = steep;
            splitEvenly(counts, trailCount - steep, random, Role.OUTWARD, Role.LOFTED);
        }

        // Interleave in bearing order. Golden-angle construction indices are not angular neighbors.
        Integer[] bearings = new Integer[trailCount];
        Arrays.setAll(bearings, i -> i);
        Arrays.sort(bearings, Comparator.comparingDouble(i -> (i * GOLDEN_ANGLE) % TAU));
        int rotation = random.nextInt(trailCount);
        TrailSlot[] slots = new TrailSlot[trailCount];
        int[] credit = new int[roles.length];
        int loftedRank = 0;
        int landingRank = 0;
        for (int i = 0; i < trailCount; i++) {
            int next = 0;
            for (int j = 0; j < roles.length; j++) {
                credit[j] += counts[j];
                if (credit[j] > credit[next]) next = j;
            }
            credit[next] -= trailCount;
            int launch = 0;
            if (roles[next] == Role.LOFTED) {
                // One launch per time band, with a tick between adjacent bands.
                int start = switch (preset) {
                    case FISSION -> 16;
                    case FUSION -> 18;
                    default -> 10;
                };
                int window = switch (preset) {
                    case FISSION -> 41;
                    case FUSION -> 53;
                    default -> 15;
                };
                int low = start + loftedRank * window / counts[next];
                int end = start + (++loftedRank) * window / counts[next];
                launch = random.nextInt(low, loftedRank == counts[next] ? end : end - 1);
            }
            int rank = roles[next] == Role.LANDING ? landingRank++ : -1;
            slots[bearings[(i + rotation) % trailCount]] =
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
