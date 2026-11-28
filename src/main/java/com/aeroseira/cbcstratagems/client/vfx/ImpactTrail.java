// SPDX-License-Identifier: MIT
package com.aeroseira.cbcstratagems.client.vfx;

import com.aeroseira.cbcstratagems.registry.ModParticleTypes;
import com.aeroseira.cbcstratagems.stratagem.StrikeImpactVfxPreset;
import java.util.SplittableRandom;
import net.minecraft.client.Minecraft;

/**
 * One ejected debris streak and its smoke wake.
 * Ground strikes mix returning clods with a fan of low outward streaks and high plumes.
 */
final class ImpactTrail {
    private final int launch, flightTicks, sparkPeriod, sparkPhase, sparkBurst;
    private final double angle, startRadius, startY, speed, lift, drag, bend, widthScale;
    private final boolean heavy, stone, lands, lofted, initialNuclear;

    private final double launchLeanHeight;
    private final double wakeWidthScale, wakeLifeScale, heat, burnDuration;
    private final float wakeShade, warmth;

    ImpactTrail(int index, int count, ImpactPlume plume, SplittableRandom random) {
        heavy = plume.preset == StrikeImpactVfxPreset.HEAVY;
        boolean grounded = plume.ground.connected;
        var variation = plume.variation;
        var slot = variation.trailSlot(index, plume.preset, grounded, random);
        lands = slot.role() == ImpactVariation.Role.LANDING;
        lofted = slot.role() == ImpactVariation.Role.LOFTED;
        boolean nuclear = plume.preset.nuclear();
        if (lofted) launch = slot.loftedLaunch();
        else if (lands) launch = 1 + random.nextInt(heavy ? 3 : 9);
        else launch = heavy && index >= (count * 3) / 4 ? 1 + random.nextInt(2) : 0;
        launchLeanHeight = nuclear && lofted ? plume.nuclearCoreHeight(launch) : 0;
        initialNuclear = nuclear && launch == 0;
        // The golden angle separates the leading rays as well as the full fan.
        angle = plume.bearing + index * ImpactVariation.GOLDEN_ANGLE + (random.nextDouble() - .5) * .22;
        double tierScale = switch (plume.preset) {
            case HEAVY -> 1.00;
            case SUPER_HEAVY -> 1.68;
            case FISSION -> 2.35;
            case FUSION -> 3.00;
        };
        widthScale = heavy ? 1 : .32 + .72 * tierScale;
        stone = random.nextBoolean();
        boolean ember = lofted || random.nextDouble() < (heavy ? .55 : .58 + .14 * tierScale);
        // Derive appearance from the sampled bearing without advancing the shared trajectory RNG.
        var profile = new SplittableRandom(Double.doubleToLongBits(angle));
        wakeWidthScale = profile.nextDouble(.72, 1.32);
        wakeLifeScale = profile.nextDouble(.78, 1.24);
        wakeShade = (float) profile.nextDouble(.87, 1.08);
        warmth = (float) profile.nextDouble(-.035, .055);
        heat = ember && (lofted || profile.nextDouble() >= .16) ? profile.nextDouble(.30, 1.0) : 0;
        burnDuration = profile.nextDouble(.24, .47) + .25 * heat;
        sparkPeriod = profile.nextInt(3, 8);
        sparkPhase = profile.nextInt(sparkPeriod);
        sparkBurst = heat > .72 ? 2 : 1;

        if (lands) {
            double elevation = (heavy ? .65 : .97) + variation.fanElevation
                    + (random.nextDouble() - .5) * .42 * variation.fanSpread;
            double launchRoll = random.nextDouble();
            startRadius = .6 + random.nextDouble() * .9;
            startY = .85;
            if (heavy) {
                bend = .135 + random.nextDouble() * .04;
                double velocity = 1.75 + 1.20 * launchRoll;
                speed = velocity * Math.cos(elevation);
                lift = velocity * Math.sin(elevation);
            } else {
                // Stretch time along the same arc. At hangTime the clod returns to launch height.
                double range = plume.preset.ring * (1.35 + .78 * launchRoll);
                double hangTime = nuclear ? slot.nuclearHangTime(plume.preset, random.nextDouble()) * variation.durationScale
                        : random.nextDouble(65, 96);
                speed = range / hangTime;
                lift = speed * Math.tan(elevation);
                bend = 2 * lift / hangTime;
            }
            drag = 1.0;
            int t = 1;
            while (height(t) > landingFloor(plume, radius(t))) {
                t++;
            }
            flightTicks = t;
            return;
        }

        if (lofted) {
            // Emerge from the rising fireball and burn out while still climbing above its crown.
            if (nuclear) {
                boolean fusion = plume.preset == StrikeImpactVfxPreset.FUSION;
                int flight = random.nextInt(fusion ? 234 : 186, fusion ? 295 : 235);
                flightTicks = Math.max((int) Math.round(flight * variation.durationScale),
                        (int) Math.ceil(plume.peakTick()) + 2 - launch);
            } else {
                flightTicks = random.nextInt(85, 98);
            }
            startRadius = plume.radius * random.nextDouble(.18, .35);
            startY = nuclear ? launchLeanHeight : plume.fireballHeight(launch) * .65;
            double climb = plume.height * random.nextDouble(1.05, 1.35);
            speed = plume.preset.ring * random.nextDouble(.85, 1.15) / flightTicks;
            drag = 1;
            bend = 1.7 * climb / (flightTicks * flightTicks);
            lift = climb / flightTicks + .5 * bend * flightTicks;
            return;
        }

        boolean outward = slot.role() == ImpactVariation.Role.OUTWARD;
        double center = grounded ? (heavy ? 1.03 : .90) : (heavy ? .475 : .72);
        double spread = grounded ? (heavy ? .74 : .82) : (heavy ? 1.45 : 1.02);
        double elevation = outward ? random.nextDouble(.42, .76)
                : center + variation.fanElevation + (random.nextDouble() - .5) * spread * variation.fanSpread;
        double velocity = (2.55 + random.nextDouble() * 1.75) * tierScale;
        startRadius = (.45 + random.nextDouble() * 1.15) * (heavy ? 1.0 : 1.15);
        startY = grounded ? .65 + random.nextDouble() * .85 : (random.nextDouble() - .5) * 1.6;
        if (outward) {
            velocity *= 1.24;
            speed = velocity * Math.cos(elevation);
            lift = velocity * Math.sin(elevation);
        } else {
            speed = velocity * Math.cos(elevation) * (heavy ? .84 : .94);
            lift = velocity * Math.sin(elevation) * (initialNuclear ? 1.07 : 1);
        }
        drag = (heavy ? .84 + random.nextDouble() * .05 : .912 + random.nextDouble() * .031)
                + (initialNuclear ? .004 : 0) + (outward ? .022 : 0);
        bend = .042 + random.nextDouble() * .026;

        int maxTicks = switch (plume.preset) {
            case HEAVY -> 6 + random.nextInt(4);
            case SUPER_HEAVY -> 14 + random.nextInt(4);
            case FISSION -> 22 + random.nextInt(4);
            case FUSION -> 27 + random.nextInt(4);
        };
        if (outward) maxTicks += 3;
        int t = 1;
        // Stop emitting before the trajectory ever turns downward toward the ground.
        while (t < maxTicks && ((!grounded && lift <= 0) || height(t + 1) > height(t) + .12)) {
            t++;
        }
        flightTicks = t;
    }

    private double travel(double tick) {
        if (tick <= 0) return 0;
        if (drag >= .9999) return tick;
        return (1.0 - Math.pow(drag, tick)) / (1.0 - drag);
    }

    private double landingFloor(ImpactPlume plume, double distance) {
        // The 380 mm polar height field stops at the dust ring. Its longest clods now clear that ring.
        if (heavy && distance > plume.preset.ring * plume.variation.ringScale) {
            double surface = plume.ground.surfaceHeight(Minecraft.getInstance().level, plume.pos,
                    distance * Math.cos(angle), distance * Math.sin(angle));
            if (Double.isFinite(surface)) return surface;
        }
        return plume.debrisFloor(angle, distance);
    }

    private double radius(double tick) {
        return startRadius + speed * travel(tick);
    }

    private double height(double tick) {
        return startY + lift * travel(tick) - .5 * bend * tick * tick;
    }

    double extent() {
        double top = startY + (lands ? lift * lift / (2 * bend) : Math.max(0, lift) * travel(flightTicks));
        if (lofted) top = height(flightTicks);
        // Leave room for free-moving tip sparks, wind drift and billboard edges.
        return Math.max(Math.max(radius(flightTicks) + .10 * launchLeanHeight, -height(flightTicks)), top) + 32;
    }

    boolean active(ImpactPlume plume) {
        int t = plume.age - launch;
        return t >= 0 && t < flightTicks;
    }

    int steps(int age) {
        int t = age - launch;
        if (lands) return t == 0 || brightTip(t) ? 2 : 1;
        if (lofted) return brightTip(t) ? 2 : 1;
        return brightTip(t) ? 3 : 2;
    }

    private boolean brightTip(int t) {
        return heat > 0 && t < flightTicks * burnDuration && (t + sparkPhase) % sparkPeriod < sparkBurst;
    }

    void shed(ImpactPlume plume, SplittableRandom random, int pass) {
        int t = plume.age - launch;
        boolean superHeavy = plume.preset == StrikeImpactVfxPreset.SUPER_HEAVY;

        if (lands) {
            // Reserve the first slot for the clod at launch and its intermittent sparks in flight.
            if (!heavy && (t == 0 || brightTip(t))) pass = 1 - pass;
            double r = radius(t);
            double y = height(t);
            if (pass == 1 && t == 0) {
                var type = stone ? ModParticleTypes.DUST : heat > 0 ? ModParticleTypes.UNDERLIT_SMOKE : ModParticleTypes.SMOKE;
                var clod = plume.particle(type.get(), angle, startRadius, startY, speed, lift + bend * .5, 0,
                        1.05 * widthScale, flightTicks);
                clod.ballistic(bend, plume.pos.y + landingFloor(plume, radius(flightTicks)));
                if (heavy || superHeavy) plume.variation.tint(clod, .46f, .43f, .41f);
                return;
            }
            if (pass == 1) {
                var spark = plume.particle(ModParticleTypes.SPARK.get(), angle, r, y, speed * .35,
                        (lift - bend * t) * .42, 0, .44 * widthScale, 11);
                spark.ballistic(.12, plume.pos.y + landingFloor(plume, r));
                return;
            }
            double width = (1.55 + .45 * random.nextDouble()) * (heavy ? .82 : widthScale);
            int life = heavy ? random.nextInt(44, 64) : random.nextInt(56, 80);
            if (plume.preset.nuclear()) life += 6;
            var puff = wake(plume, random, (double) t / flightTicks, r, y, speed * .06, .035, 1.0,
                    width, life, .25, heavy ? .42f : superHeavy ? .48f : .78f);
            puff.expandFrom(.36f, .86f);
            return;
        }

        // Stagger bright tips across the fan; even a single allocated pass can show them.
        if (!heavy && brightTip(t)) pass = (pass + 2) % 3;
        double frac = switch (pass) {
            case 0 -> .35;
            case 1 -> .85;
            default -> 1.0;
        };
        double sample = t + frac;
        double r = radius(sample);
        double y = height(sample);
        double decay = Math.pow(drag, sample);
        double tipLift = lofted ? lift - bend * sample : lift * decay;

        if (pass == 2) {
            // Fast skyward spark at the leading tip that brakes and burns out high in the air.
            var spark = plume.particle(ModParticleTypes.SPARK.get(), angle, r, y,
                    speed * decay * .68, Math.max(.22, tipLift * .72), 0, (.52 + random.nextDouble() * .28) * widthScale,
                    7 + random.nextInt(6));
            if (launchLeanHeight > 0) spark.tilt(plume.variation, launchLeanHeight);
            spark.skyward(.86f, lofted ? 0 : .022);
            return;
        }

        double progress = sample / Math.max(1.0, flightTicks);
        // Conventional rounds skew heavily toward dark black soot; nukes carry paler dust/condensation.
        double width = (2.15 - .60 * progress + .45 * random.nextDouble()) * (heavy ? .84 : widthScale);
        int life = switch (plume.preset) {
            case HEAVY -> random.nextInt(56, 82);
            case SUPER_HEAVY -> (int) Math.round(random.nextInt(60, 94) * (lofted ? 1.35 : 1));
            case FISSION, FUSION -> lofted ? random.nextInt(86, 138) : random.nextInt(64, 108);
        };
        float shade = heavy ? .37f + random.nextFloat() * .13f
                : superHeavy ? .44f + random.nextFloat() * .15f : 1f;
        var puff = wake(plume, random, progress, r, y, speed * decay * .13, Math.max(.03, tipLift * .10), .92,
                width, life, plume.preset.nuclear() ? .42 : .16, shade);
        if (launchLeanHeight > 0) puff.tilt(plume.variation, launchLeanHeight);
        puff.skyward(.93f, 0);
        puff.expandFrom(.34f, (float) (.93 - .16 * progress));
    }

    private ImpactParticle wake(ImpactPlume plume, SplittableRandom random, double progress, double r, double y,
            double drift, double rise, double wind, double width, int life, double dustChance, float shade) {
        width *= wakeWidthScale;
        life = (int) Math.round(life * wakeLifeScale * (initialNuclear ? 1.25 : 1));
        // A small angular offset displaces just the wake sideways, bounded even near launch.
        double jitter = random.nextDouble(-.18, .18) * width / Math.max(Math.abs(r), width);
        double glow = heat * Math.max(0, 1 - progress / burnDuration);
        var type = ModParticleTypes.SMOKE;
        if (random.nextDouble() < glow) {
            if (glow > .48 && random.nextDouble() < glow) {
                type = plume.preset == StrikeImpactVfxPreset.FUSION ? ModParticleTypes.FUSION_FIRE : ModParticleTypes.FIRE;
                width *= .64;
                life = random.nextInt(5, 10);
                if (initialNuclear) life = (int) Math.round(life * 1.20);
            } else {
                type = ModParticleTypes.UNDERLIT_SMOKE;
                life = Math.min(life, random.nextInt(15, 27));
            }
        } else if (stone && random.nextDouble() < dustChance) {
            type = ModParticleTypes.DUST;
        }
        var puff = plume.particle(type.get(), angle + jitter, r, y, drift, rise, wind, width, life);
        if (type == ModParticleTypes.SMOKE || type == ModParticleTypes.DUST) {
            float tint = wakeShade * (type == ModParticleTypes.DUST ? 1f : shade);
            plume.variation.tint(puff, tint * (1 + warmth), tint * .98f, tint * (.96f - warmth));
        }
        return puff;
    }
}
