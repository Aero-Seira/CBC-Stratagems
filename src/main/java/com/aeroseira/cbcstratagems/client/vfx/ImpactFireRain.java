// SPDX-License-Identifier: MIT
package com.aeroseira.cbcstratagems.client.vfx;

import com.aeroseira.cbcstratagems.registry.ModParticleTypes;
import com.aeroseira.cbcstratagems.stratagem.StrikeImpactVfxPreset;
import java.util.ArrayDeque;
import java.util.SplittableRandom;

import static com.aeroseira.cbcstratagems.client.vfx.ImpactPlume.smooth;

/** Nuclear cap fallout. Each call to emit spends one granted particle, including wake samples. */
final class ImpactFireRain {
    private static final double START = .24;
    private static final double TAU = 2 * Math.PI;
    private static final double GOLDEN_ANGLE = Math.PI * (3 - Math.sqrt(5));
    private static final int MAX_CHUNKS = 6;
    private final SplittableRandom random;
    private final ArrayDeque<Chunk> chunks = new ArrayDeque<>(MAX_CHUNKS);
    private int pulseStart, pulseEnd, canopySamples, nextLaunch, nextWakeSpark;

    private record Chunk(ImpactParticle head, int birth, double size, double heat, int burnTicks, double floor,
                         boolean darkDebris) {}

    ImpactFireRain(SplittableRandom random) {
        this.random = random;
    }

    boolean started(ImpactPlume plume) {
        return plume.age > START * plume.duration;
    }

    double weight(ImpactPlume plume, double t) {
        if (!started(plume)) return 0;
        if (plume.age >= pulseEnd) {
            pulseStart = plume.age;
            pulseEnd = pulseStart + random.nextInt(13, 33);
        }
        double phase = (double) (plume.age - pulseStart) / (pulseEnd - pulseStart);
        double pulse = Math.sin(Math.PI * phase);
        double envelope = smooth((t - START) / .065) * (1 - smooth((t - .62) / .38));
        return (plume.preset == StrikeImpactVfxPreset.FUSION ? 10.2 : 8.2) * envelope * (.48 + .72 * pulse * pulse);
    }

    void emit(ImpactPlume plume) {
        chunks.removeIf(chunk -> !chunk.head.isAlive());
        boolean launch = chunks.size() < MAX_CHUNKS && plume.age >= nextLaunch && random.nextDouble() < .23;
        Chunk next = chunks.peekFirst();
        if (!launch && next != null && next.birth < plume.age && random.nextDouble() < .63) {
            shed(plume, next);
            chunks.addLast(chunks.removeFirst());
            return;
        }

        var v = plume.variation;
        // Advance once per canopy birth, even when wake samples interrupt a tick's grants.
        double angle = plume.bearing + canopySamples++ * GOLDEN_ANGLE + random.nextDouble(-.035, .035);
        double band = Math.sqrt(random.nextDouble());
        double rise = plume.rise(plume.age);
        double r = plume.crownRadius(rise) * band;
        // Follow the vaulted lower crown, with births at different depths inside its smoke.
        double y = plume.height * rise * (.90 - .18 * band * band + .026 * v.scallop(angle, plume.age)
                + random.nextDouble(-.025, .045));
        double x = Math.cos(angle) * r + v.leanX * y;
        double z = Math.sin(angle) * r + v.leanZ * y;
        double floor = plume.ground.connected
                ? plume.pos.y + plume.ground.offset(Math.atan2(z, x), Math.hypot(x, z)) : Double.NEGATIVE_INFINITY;
        if (launch) {
            if (random.nextDouble() < .27 && chunks.stream().filter(Chunk::darkDebris).count() < 2) {
                launchDebris(plume, angle, r, y, floor);
            } else {
                launchChunk(plume, angle, r, y, floor);
            }
            nextLaunch = plume.age + random.nextInt(7, 19);
        } else {
            looseEmber(plume, angle, r, y, floor);
        }
    }

    private void launchChunk(ImpactPlume plume, double angle, double r, double y, double floor) {
        boolean heavy = random.nextBoolean();
        double heat = random.nextDouble(.25, 1);
        double size = random.nextDouble(.88, 1.65);
        var type = heat > .56 ? plume.flame() : ModParticleTypes.UNDERLIT_SMOKE.get();
        var head = plume.particle(type, angle, r, y, random.nextDouble(.14, .66),
                -random.nextDouble(.38, .82), random.nextDouble(.7, 3), size, random.nextInt(48, 79));
        head.tilt(plume.variation, y);
        // Gravity acts before movement and drag after it, so terminal travel is acceleration / (1 - drag).
        head.falling(heavy ? random.nextDouble(.038, .054) : random.nextDouble(.027, .042),
                (float) (heavy ? random.nextDouble(.938, .950) : random.nextDouble(.920, .948)), floor);
        tint(plume, head);
        chunks.addLast(new Chunk(head, plume.age, size, heat, random.nextInt(14, 32), floor, false));
    }

    private void launchDebris(ImpactPlume plume, double angle, double r, double y, double floor) {
        double size = random.nextDouble(1.10, 1.80);
        var head = plume.particle(ModParticleTypes.SMOKE.get(), angle, r, y, random.nextDouble(.28, .85),
                -random.nextDouble(.52, .92), 0, size, random.nextInt(62, 97));
        head.tilt(plume.variation, y);
        float drag = (float) random.nextDouble(.945, .956);
        // Couple gravity to drag to keep terminal travel within the heavier clod's fall-speed band.
        double gravity = random.nextDouble(Math.max(.048, 1.10 * (1 - drag)), Math.min(.064, 1.45 * (1 - drag)));
        head.falling(gravity, drag, floor);
        soot(plume, head, random.nextDouble(.22, .34));
        chunks.addLast(new Chunk(head, plume.age, size, 0, 1, floor, true));
    }

    private void looseEmber(ImpactPlume plume, double angle, double r, double y, double floor) {
        boolean drifting = random.nextDouble() < .55;
        boolean ash = drifting && random.nextDouble() < .35;
        var type = ModParticleTypes.SPARK.get();
        if (ash) type = ModParticleTypes.SMOKE.get();
        else if (drifting && random.nextBoolean()) type = plume.flame();
        double size = drifting ? random.nextDouble(.35, 1.10) : random.nextDouble(.53, 1.65);
        var p = plume.particle(type, angle, r, y, random.nextDouble(-.08, .49),
                drifting ? -random.nextDouble(.06, .40) : -random.nextDouble(.45, .75),
                random.nextDouble(.55, 3.6), size, drifting ? random.nextInt(78, 146) : random.nextInt(35, 88));
        p.tilt(plume.variation, y);
        p.falling(drifting ? random.nextDouble(.005, .023) : random.nextDouble(.028, .045),
                (float) (drifting ? random.nextDouble(.915, .963) : random.nextDouble(.935, .950)), floor);
        if (drifting) {
            double crosswind = plume.bearing + Math.PI / 2;
            p.curl(Math.cos(crosswind), Math.sin(crosswind), random.nextDouble(.35, 1.2),
                    random.nextDouble(TAU), random.nextDouble(5, 12));
        }
        if (ash) {
            float grey = (float) random.nextDouble(.62, .86);
            plume.variation.tint(p, grey, .93f * grey, .89f * grey);
        } else {
            tint(plume, p);
        }
    }

    private void shed(ImpactPlume plume, Chunk chunk) {
        var step = chunk.head.lastStep();
        // Sample along the head's last actual step, including drag, drift and the canopy lean.
        var pos = chunk.head.getPos().add(step.scale(-random.nextDouble(.12, .98)));
        double heat = chunk.heat * (1 - smooth((double) (plume.age - chunk.birth) / chunk.burnTicks));
        // Even interleaved chunks share this cooldown. Nearby wake samples stay smoky.
        boolean spark = plume.age >= nextWakeSpark && random.nextDouble() < (chunk.darkDebris ? .04 : .32 * heat);
        var type = spark ? ModParticleTypes.SPARK
                : random.nextDouble() < heat ? ModParticleTypes.UNDERLIT_SMOKE : ModParticleTypes.SMOKE;
        double inherit = spark ? random.nextDouble(.58, .92) : random.nextDouble(.025, .11);
        double width = chunk.size * (.48 + .42 * heat) * random.nextDouble(.67, 1.05);
        var p = plume.particleAt(type.get(), pos.x, pos.y, pos.z,
                step.x * inherit + random.nextDouble(-.09, .09), step.y * inherit,
                step.z * inherit + random.nextDouble(-.09, .09), spark ? .60 * width : width,
                spark ? random.nextInt(6, 15) : chunk.darkDebris ? random.nextInt(26, 45) : random.nextInt(11, 23));
        if (spark) {
            nextWakeSpark = plume.age + 6;
            p.falling(.040, .96f, chunk.floor);
            if (chunk.darkDebris) plume.variation.tint(p, .58f, .30f, .16f);
            else tint(plume, p);
        } else if (chunk.darkDebris) {
            p.expandFrom(.72f, .76f);
            soot(plume, p, random.nextDouble(.28, .42));
        } else {
            p.quickMist();
            p.expandFrom(1.38f, (float) (.55 + .32 * heat));
            if (type == ModParticleTypes.SMOKE) plume.variation.tint(p, .54f, .50f, .49f);
            else if (plume.preset == StrikeImpactVfxPreset.FUSION) plume.variation.tint(p, 1f, .65f, .43f);
        }
    }

    private void soot(ImpactPlume plume, ImpactParticle p, double value) {
        float grey = (float) value;
        plume.variation.tint(p, grey, .98f * grey, .96f * grey);
    }

    private void tint(ImpactPlume plume, ImpactParticle p) {
        float warmth = random.nextFloat();
        float value = (float) random.nextDouble(.79, 1);
        boolean fusion = plume.preset == StrikeImpactVfxPreset.FUSION;
        plume.variation.tint(p, value, value * (fusion ? .36f + .52f * warmth : .69f + .31f * warmth),
                value * (fusion ? .19f + .36f * warmth : .49f + .40f * warmth));
    }
}
