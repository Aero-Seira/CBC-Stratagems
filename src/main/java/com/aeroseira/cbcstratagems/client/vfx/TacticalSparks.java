// SPDX-License-Identifier: MIT
package com.aeroseira.cbcstratagems.client.vfx;

import com.aeroseira.cbcstratagems.compat.cbc.CbcImpactSparks;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;

final class TacticalSparks {
    private static final int LIMIT = 768;
    private static int remaining;

    enum Tier {
        BOLT(18, 40, 1.6, 3.2, 4, 60),
        HEAVY(16, 36, 1.5, 3.1, 4, 60),
        MEDIUM(5, 15, .85, 1.95, 4, 60),
        LOW(2, 5, .45, 1.10, 4, 60),
        SKIP(0, 0, 0, 0, 4, 60),
        STRAFE(6, 24, .85, 2.8, 6, 58),
        BOMBLET(5, 42, .75, 3.2, 6, 58),
        RAIL(30, 46, 1.9, 3.2, 4, 22);

        final int minCount, maxCount;
        final double minSpeed, maxSpeed, minTilt, maxTilt;

        Tier(int minCount, int maxCount, double minSpeed, double maxSpeed, double minTilt, double maxTilt) {
            this.minCount = minCount;
            this.maxCount = maxCount;
            this.minSpeed = minSpeed;
            this.maxSpeed = maxSpeed;
            this.minTilt = minTilt;
            this.maxTilt = maxTilt;
        }

        static Tier contact(RandomSource random, boolean bolt) {
            if (bolt) return BOLT;
            int roll = random.nextInt(100);
            if (roll < 18) return HEAVY;
            if (roll < 60) return MEDIUM;
            if (roll < 82) return LOW;
            return SKIP;
        }

        int sampleCount(RandomSource random) {
            if (this == STRAFE) return minCount + random.nextInt(10) + random.nextInt(10);
            if (this != BOMBLET) return Mth.nextInt(random, minCount, maxCount);
            // Leave room for occasional dense sprays when several carriers open together.
            double roll = random.nextDouble();
            return minCount + (int) ((maxCount - minCount + 1) * roll * roll * roll);
        }

        Burst sample(RandomSource random) {
            double heading = random.nextDouble() * Math.TAU;
            double tilt = Math.toRadians(Mth.nextDouble(random, minTilt, maxTilt));
            double x = Math.cos(heading), z = Math.sin(heading);
            var axis = new Vec3(Math.sin(tilt) * x, Math.cos(tilt), Math.sin(tilt) * z);
            var tangent = new Vec3(-z, 0, x);
            return new Burst(sampleCount(random), Mth.nextDouble(random, minSpeed, maxSpeed),
                    axis, tangent, axis.cross(tangent), Mth.nextDouble(random, .16, .38),
                    Mth.nextFloat(random, .96f, 1), Mth.nextFloat(random, .89f, .98f));
        }
    }

    record Burst(int count, double speed, Vec3 axis, Vec3 tangentU, Vec3 tangentV, double cone,
                 float green, float blue) {
        Vec3 velocity(RandomSource random) {
            double angle = random.nextDouble() * Math.TAU;
            double radius = cone * Math.sqrt(random.nextDouble());
            if (random.nextInt(18) == 0) radius *= 1.4;
            var direction = axis.add(tangentU.scale(radius * Math.cos(angle)))
                    .add(tangentV.scale(radius * Math.sin(angle))).normalize();
            double magnitude = speed * Mth.nextDouble(random, .74, 1.24);
            var velocity = direction.scale(magnitude);
            if (velocity.y >= .08) return velocity;
            // Lift grazing sparks above the floor while preserving the sampled launch speed.
            double horizontalScale = Math.sqrt(magnitude * magnitude - .08 * .08) / velocity.horizontalDistance();
            return new Vec3(velocity.x * horizontalScale, .08, velocity.z * horizontalScale);
        }

        static float jitter(float channel, RandomSource random) {
            return Math.min(1f, channel + Mth.nextFloat(random, -.015f, .015f));
        }
    }

    private TacticalSparks() {}

    static void beginTick(int divisor) {
        remaining = LIMIT / divisor;
    }

    static void emit(ClientLevel world, Vec3 at, Tier tier, int divisor) {
        if (tier == Tier.SKIP || remaining == 0) return;
        var random = world.random;
        var burst = tier.sample(random);
        int count = Math.min(remaining, Math.ceilDiv(burst.count, divisor));
        remaining -= count;
        for (int i = 0; i < count; i++) {
            var root = at.add(Mth.nextDouble(random, -.12, .12), Mth.nextDouble(random, .06, .20),
                    Mth.nextDouble(random, -.12, .12));
            CbcImpactSparks.spawn(world, root, burst.velocity(random),
                    tier == Tier.STRAFE ? burst.green : Burst.jitter(burst.green, random),
                    tier == Tier.STRAFE ? burst.blue : Burst.jitter(burst.blue, random));
        }
    }
}
