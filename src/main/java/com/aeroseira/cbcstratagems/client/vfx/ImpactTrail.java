// SPDX-License-Identifier: MIT
package com.aeroseira.cbcstratagems.client.vfx;

import com.aeroseira.cbcstratagems.registry.ModParticleTypes;
import com.aeroseira.cbcstratagems.stratagem.StrikeImpactVfxPreset;
import java.util.SplittableRandom;

/**
 * One ejected debris streak and its smoke wake.
 * Most streaks punch violently skyward and vanish high in the air (like CBC HE),
 * while a small subset (~20%) are heavy ballistic clods that arc back to the ground.
 */
final class ImpactTrail {
    private final int launch, flightTicks;
    private final double angle, startRadius, startY, speed, lift, drag, bend;
    private final boolean stone, ember, lands;

    ImpactTrail(int index, int count, ImpactPlume plume, SplittableRandom random) {
        boolean heavy = plume.preset == StrikeImpactVfxPreset.HEAVY;
        boolean grounded = plume.ground.connected;
        var variation = plume.variation;
        // Distribute the exact sampled number of landing clods evenly through the fan.
        lands = grounded && (index * variation.landingCount + variation.landingOffset) % count < variation.landingCount;
        // Punch almost all streaks out immediately on detonation so impact feels violent and instantaneous.
        launch = lands ? 1 + random.nextInt(3) : (index < (count * 3) / 4 ? 0 : 1 + random.nextInt(2));
        // The golden angle separates the leading rays as well as the full fan.
        angle = plume.bearing + index * 2.3999632297 + (random.nextDouble() - .5) * .22;
        double tierScale = switch (plume.preset) {
            case HEAVY -> 1.00;
            case SUPER_HEAVY -> 1.32;
            case FISSION -> 1.65;
            case FUSION -> 1.95;
        };
        stone = random.nextBoolean();
        ember = random.nextDouble() < (heavy ? .55 : .70);

        if (lands) {
            double elevation = .65 + variation.fanElevation + (random.nextDouble() - .5) * .42 * variation.fanSpread;
            double velocity = (1.75 + random.nextDouble() * .95) * Math.sqrt(tierScale);
            startRadius = .6 + random.nextDouble() * .9;
            startY = .85;
            speed = velocity * Math.cos(elevation);
            lift = velocity * Math.sin(elevation);
            drag = 1.0;
            bend = .135 + random.nextDouble() * .04;
            int t = 1;
            while (height(t) > plume.ground.offset(angle, radius(t))) {
                t++;
            }
            flightTicks = t;
            return;
        }

        // Strongly skyward fan on ground strikes, matching CBC's upward slamming splash; wider fan in mid-air.
        double center = grounded ? (heavy ? 1.03 : .97) : .475;
        double spread = grounded ? (heavy ? .74 : .78) : 1.45;
        double elevation = center + variation.fanElevation + (random.nextDouble() - .5) * spread * variation.fanSpread;
        double velocity = (2.55 + random.nextDouble() * 1.75) * tierScale;
        startRadius = (.45 + random.nextDouble() * 1.15) * (heavy ? 1.0 : 1.15);
        startY = grounded ? .65 + random.nextDouble() * .85 : (random.nextDouble() - .5) * 1.6;
        speed = velocity * Math.cos(elevation) * (heavy ? .84 : .94);
        lift = velocity * Math.sin(elevation);
        drag = .84 + random.nextDouble() * .05;
        bend = .042 + random.nextDouble() * .026;

        int maxTicks = switch (plume.preset) {
            case HEAVY -> 6 + random.nextInt(4);
            case SUPER_HEAVY -> 7 + random.nextInt(4);
            case FISSION -> 8 + random.nextInt(4);
            case FUSION -> 9 + random.nextInt(4);
        };
        int t = 1;
        // Stop emitting before the trajectory ever turns downward toward the ground.
        while (t < maxTicks && (!grounded || height(t + 1) > height(t) + .12)) {
            t++;
        }
        flightTicks = t;
    }

    private double travel(double tick) {
        if (tick <= 0) return 0;
        if (drag >= .9999) return tick;
        return (1.0 - Math.pow(drag, tick)) / (1.0 - drag);
    }

    private double radius(double tick) {
        return startRadius + speed * travel(tick);
    }

    private double height(double tick) {
        return startY + lift * travel(tick) - .5 * bend * tick * tick;
    }

    boolean active(ImpactPlume plume) {
        int t = plume.age - launch;
        return t >= 0 && t < flightTicks;
    }

    int steps(int age) {
        int t = age - launch;
        if (lands) return t == 0 || t % 3 == 0 ? 2 : 1;
        return ember && t <= flightTicks / 2 ? 3 : 2;
    }

    void shed(ImpactPlume plume, SplittableRandom random, int pass) {
        int t = plume.age - launch;
        boolean heavy = plume.preset == StrikeImpactVfxPreset.HEAVY;
        boolean superHeavy = plume.preset == StrikeImpactVfxPreset.SUPER_HEAVY;

        if (lands) {
            double r = radius(t);
            double y = height(t);
            if (pass == 1 && t == 0) {
                var type = stone ? ModParticleTypes.DUST : ModParticleTypes.UNDERLIT_SMOKE;
                var clod = plume.particle(type.get(), angle, startRadius, startY, speed, lift + bend * .5, 0,
                        1.05, flightTicks);
                clod.ballistic(bend, plume.pos.y + plume.ground.offset(angle, radius(flightTicks)));
                if (heavy || superHeavy) plume.variation.tint(clod, .46f, .43f, .41f);
                return;
            }
            if (pass == 1) {
                var spark = plume.particle(ModParticleTypes.SPARK.get(), angle, r, y, speed * .35,
                        (lift - bend * t) * .42, 0, .44, 11);
                spark.ballistic(.12, plume.pos.y + plume.ground.offset(angle, r));
                return;
            }
            var type = stone && random.nextFloat() < .25f ? ModParticleTypes.DUST : ModParticleTypes.SMOKE;
            double width = (1.55 + .45 * random.nextDouble()) * (heavy ? .82 : 1.0);
            var smoke = plume.particle(type.get(), angle, r, y, speed * .06, .035, 1.0,
                    width, (heavy ? 52 : 42) + random.nextInt(18));
            if (type == ModParticleTypes.SMOKE) {
                float tint = heavy ? .42f : superHeavy ? .48f : .78f;
                plume.variation.tint(smoke, tint, tint * .97f, tint * .95f);
            }
            smoke.expandFrom(.36f, .86f);
            return;
        }

        double frac = switch (pass) {
            case 0 -> .35;
            case 1 -> .85;
            default -> 1.0;
        };
        double sample = t + frac;
        double r = radius(sample);
        double y = height(sample);
        double decay = Math.pow(drag, sample);

        if (pass == 2) {
            // Fast skyward spark at the leading tip that brakes and burns out high in the air.
            var spark = plume.particle(ModParticleTypes.SPARK.get(), angle, r, y,
                    speed * decay * .68, Math.max(.22, lift * decay * .72), 0, .52 + random.nextDouble() * .28,
                    7 + random.nextInt(6));
            spark.skyward(.86f, .022);
            return;
        }

        double progress = sample / Math.max(1.0, flightTicks);
        // Conventional rounds skew heavily toward dark black soot; nukes carry paler dust/condensation.
        var type = (plume.preset.nuclear() && stone && random.nextFloat() < .42f)
                || (!plume.preset.nuclear() && stone && random.nextFloat() < .16f)
                ? ModParticleTypes.DUST : ModParticleTypes.SMOKE;
        double width = (2.15 - .60 * progress + .45 * random.nextDouble()) * (heavy ? .84 : 1.08);
        int baseLife = heavy ? 72 : superHeavy ? 64 : 52;
        var smoke = plume.particle(type.get(), angle, r, y,
                speed * decay * .13, Math.max(.03, lift * decay * .10), .92,
                width, baseLife + random.nextInt(32));
        if (type == ModParticleTypes.SMOKE) {
            if (heavy) {
                float s = .37f + random.nextFloat() * .13f;
                plume.variation.tint(smoke, s, s * .98f, s * .96f);
            } else if (superHeavy) {
                float s = .44f + random.nextFloat() * .15f;
                plume.variation.tint(smoke, s, s * .97f, s * .94f);
            }
        }
        smoke.skyward(.93f, 0);
        smoke.expandFrom(.34f, (float) (.93 - .16 * progress));
    }
}
