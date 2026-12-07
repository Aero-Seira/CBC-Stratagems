// SPDX-License-Identifier: MIT
package com.aeroseira.cbcstratagems.client.vfx;

import com.aeroseira.cbcstratagems.client.vfx.ImpactGeometry.Starburst;
import com.aeroseira.cbcstratagems.network.TacticalImpactPacket;
import com.aeroseira.cbcstratagems.network.TacticalImpactPacket.Kind;
import com.aeroseira.cbcstratagems.registry.ModParticleTypes;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

/** Short emitters share the plume particle pool, density field and optical render pass. */
public final class TacticalImpactVfx {
    private static final ArrayDeque<Effect> ACTIVE = new ArrayDeque<>();
    private static int bombletVoices, strafeVoices;
    private static int remainingBirths;

    record Dash(double start, double end) {
        static Dash sample(RandomSource random) {
            double length = Mth.nextDouble(random, .08, .42);
            double start = Mth.nextDouble(random, 0, 1 - length);
            return new Dash(start, start + length);
        }
    }

    record Bolt(Vec3 from, Vec3 to, double halo, double core, double arrival,
                double hold, double end, double intensity, int shears, double flank, double shearLength,
                List<Dash> dashes) {
        static Bolt airburst(Vec3 from, Vec3 to, Dash dash, double scale) {
            return new Bolt(from, to, 0, Mth.lerp(scale, .014, .052), 0, .50,
                    Mth.lerp(scale, 1.1, 2.1), 1, 0, 0, 0, List.of(dash));
        }

        private static int shearCount(double scale, RandomSource random) {
            return scale > .40 ? 1 + random.nextInt(2) : 0;
        }

        private static double flank(RandomSource random) {
            return (random.nextBoolean() ? 1 : -1) * Mth.nextDouble(random, .38, .75);
        }

        static Bolt strafe(Vec3 from, Vec3 to, RandomSource random) {
            double length = from.distanceTo(to);
            double scale = Math.clamp((length - 1) / 3.2, 0, 1);
            double clipped = Math.min(1, length);
            return new Bolt(from, to, clipped * Mth.lerp(scale, .10, .58), clipped * Mth.lerp(scale, .035, .20),
                    0, .36, 1.55, Mth.lerp(scale, .70, 1), scale > .55 && random.nextInt(3) == 0 ? 1 : 0,
                    flank(random), Mth.nextDouble(random, .60, .90), List.of());
        }

        static Bolt cluster(Vec3 from, Vec3 to, boolean bomblet, RandomSource random) {
            double length = from.distanceTo(to);
            double scale = Math.clamp(bomblet ? (length - 1.4) / 6.1 : (length - 1.5) / 3, 0, 1);
            // Terrain may clip below the nominal minimum. Keep those stubs proportionally thin.
            double clipped = Math.min(1, length / (bomblet ? 1.4 : 1.5));
            double arrival = Mth.nextDouble(random, .12, .22);
            return new Bolt(from, to, clipped * Mth.lerp(scale, bomblet ? .16 : .07, bomblet ? 1.05 : .48),
                    clipped * Mth.lerp(scale, bomblet ? .055 : .022, bomblet ? .36 : .15),
                    arrival, arrival + Mth.lerp(scale, .30, .70), Mth.lerp(scale, 1.2, 2.3),
                    Mth.lerp(scale, .58, 1), shearCount(scale, random), flank(random), Mth.nextDouble(random, .60, .90), List.of());
        }
    }
    record Contact(Vec3 point, int index, int arrival) {}

    static final class Effect {
        private final TacticalImpactPacket packet;
        private final long start;
        private final List<Contact> contacts = new ArrayList<>();
        final List<Bolt> bolts = new ArrayList<>();
        long boltContacts;
        private int expiry = 20;
        private Contact firstContact;
        private final int seed;
        private int lastAge = -1;

        Effect(TacticalImpactPacket packet, long start) {
            this.packet = packet;
            this.start = start;
            seed = net.minecraft.util.Mth.murmurHash3Mixer(packet.center().hashCode() ^ Long.hashCode(start));
        }

        void selectContacts(int divisor) {
            var hits = new ArrayList<Contact>();
            for (int i = 0; i < packet.points().size(); i++) {
                if ((packet.contactMask() & (1L << i)) == 0) continue;
                int arrival = packet.contactArrival(i, start);
                expiry = Math.max(expiry, arrival + 14);
                hits.add(new Contact(packet.points().get(i), i, arrival));
            }
            var random = RandomSource.create(seed);
            int count = Math.min(hits.size(), Math.max(4, (4 + random.nextInt(7)) / divisor));
            if (count == 0) return;
            // Sample without replacement. Reserve the first priority contact for a confirmed entity.
            var picks = new ArrayList<Contact>(count);
            var targets = hits.stream().filter(c -> (packet.entityMask() & 1L << c.index) != 0).toList();
            var pool = new ArrayList<>(hits);
            if (!targets.isEmpty()) {
                var target = targets.get(random.nextInt(targets.size()));
                picks.add(target);
                pool.remove(target);
            }
            while (picks.size() < count) picks.add(pool.remove(random.nextInt(pool.size())));

            int priorityCount = count < 2 ? count : 2 + random.nextInt(Math.min(count, 4) - 1);
            record Ray(Vec3 root, Vec3 contact, Dash dash, double visibleLength) {}
            var rays = new ArrayList<Ray>(count);
            double shortest = Double.POSITIVE_INFINITY, longest = 0;
            for (int i = 0; i < count; i++) {
                var contact = picks.get(i);
                if (i < priorityCount) boltContacts |= 1L << contact.index;
                Vec3 root = blastRoot(packet.center(), random, .35, .90);
                Dash dash = Dash.sample(random);
                double length = root.lerp(contact.point, dash.start).distanceTo(root.lerp(contact.point, dash.end));
                rays.add(new Ray(root, contact.point, dash, length));
                shortest = Math.min(shortest, length);
                longest = Math.max(longest, length);
            }
            for (var ray : rays) {
                double relative = longest == shortest ? 1 : (ray.visibleLength - shortest) / (longest - shortest);
                bolts.add(Bolt.airburst(ray.root, ray.contact, ray.dash, relative));
            }
            for (int i = 0; i < hits.size(); i++) {
                Contact hit = hits.get(i);
                if ((boltContacts & 1L << hit.index) != 0) contacts.addFirst(hit);
                else if (i % divisor == 0) contacts.add(hit);
            }
        }

        boolean expired(double age) { return age >= expiry; }

        TacticalImpactPacket packet() { return packet; }
        double groundWave(Vec3 eye, double age) {
            if (firstContact == null) return 0;
            double distance = eye.distanceTo(firstContact.point);
            return Math.max(0, 1 - distance / 60) * Math.exp(-(age - firstContact.arrival) / 4);
        }
        long start() { return start; }
    }

    private TacticalImpactVfx() {}

    static Iterable<Effect> effects() { return ACTIVE; }
    static boolean hasEffects() { return !ACTIVE.isEmpty(); }

    static void clear() {
        ACTIVE.clear();
    }

    public static void start(TacticalImpactPacket packet) {
        var world = Minecraft.getInstance().level;
        StrikeImpactVfx.bind(world);
        if (world == null) return;
        if (ACTIVE.size() == 192) ACTIVE.removeFirst();
        // Start on a complete client tick so packets arriving between frames cannot show an
        // optical core one tick before the matching bolts, particles and sparks.
        ACTIVE.addLast(new Effect(packet, world.getGameTime() + 1 + packet.delay()));
    }

    static void tick(ClientLevel world, int divisor, int budget) {
        remainingBirths = budget;
        bombletVoices = 0;
        strafeVoices = 0;
        long time = world.getGameTime();
        TacticalSparks.beginTick(divisor);
        ACTIVE.removeIf(fx -> fx.lastAge >= 0 && fx.expired(time - fx.start));
        for (var fx : ACTIVE) {
            int age = (int)(time - fx.start);
            if (age < 0 || age <= fx.lastAge) continue;
            var packet = fx.packet;
            if (fx.lastAge < 0) {
                if (packet.kind() == Kind.AIRBURST) fx.selectContacts(divisor);
                if (packet.kind() == Kind.STRAFE || packet.kind() == Kind.BOMBLET || packet.kind() == Kind.DISPERSION) shortBolts(world, fx, divisor);
                ignite(world, packet, divisor);
            }
            if (packet.kind() == Kind.AIRBURST) contacts(world, fx, age, divisor);
            fx.lastAge = age;
        }
    }

    private static void ignite(ClientLevel world, TacticalImpactPacket fx, int divisor) {
        Vec3 center = fx.center();
        boolean bomblet = fx.kind() == Kind.BOMBLET;
        boolean strafe = fx.kind() == Kind.STRAFE;
        if (!(bomblet || strafe) || ((strafe ? strafeVoices : bombletVoices) < 2
                && Minecraft.getInstance().gameRenderer.getMainCamera().getPosition().distanceToSqr(center) < fx.kind().soundProfile().radius * fx.kind().soundProfile().radius)) {
            if (bomblet) bombletVoices++;
            if (strafe) strafeVoices++;
            ImpactFeedback.tacticalSound(fx, center, bomblet ? .9f + world.random.nextFloat() * .2f : 1);
        }
        switch (fx.kind()) {
            case STRAFE -> {
                var foot = center.add(0, .16, 0);
                TacticalSparks.emit(world, center, TacticalSparks.Tier.STRAFE, divisor);
                if (world.random.nextInt(4 * divisor) == 0) explosion(world, foot);
                mist(world, foot, 1, .55, .16f, divisor);
            }
            case BOMBLET -> {
                var foot = center.add(0, .20, 0);
                TacticalSparks.emit(world, center, TacticalSparks.Tier.BOMBLET, divisor);
                if (world.random.nextInt(3 * divisor) == 0) explosion(world, foot);
                mist(world, foot, 1, .78, .20f, divisor);
            }
            case DISPERSION -> {
                cores(world, center, 1, 1.5, 4, divisor);
                mist(world, center, 1, .72, .22f, divisor);
            }
            case AIRBURST -> airburstCloud(world, center, divisor);
            case RAIL -> {
                TacticalSparks.emit(world, center, TacticalSparks.Tier.RAIL, divisor);
                mist(world, center, 2, 1.25, .28f, divisor);
                cores(world, center, 1, 1.3, 4, divisor);
                Vec3 origin = fx.points().getFirst();
                int steps = Math.clamp((int)(origin.distanceTo(center) / 4.2), 1, 64);
                for (int i = 0; i < steps; i += divisor) {
                    var p = center.lerp(origin, (i + .5) / steps);
                    puff(world, i % 3 == 0 ? ModParticleTypes.SMOKE.get() : ModParticleTypes.UNDERLIT_SMOKE.get(),
                            p, new Vec3(.04, .035, -.018), .38 + world.random.nextDouble() * .42, 20 + i % 12);
                }
            }
        }
    }

    private static Vec3 blastRoot(Vec3 origin, RandomSource random, double min, double max) {
        double angle = random.nextDouble() * Math.TAU;
        double y = Mth.nextDouble(random, -1, 1);
        double horizontal = Math.sqrt(1 - y * y);
        return origin.add(new Vec3(horizontal * Math.cos(angle), y, horizontal * Math.sin(angle))
                .scale(Mth.nextDouble(random, min, max)));
    }

    static int shortBoltCount(boolean bomblet, RandomSource random) {
        return bomblet ? 2 + random.nextInt(4) : 3 + random.nextInt(3);
    }

    private static void shortBolts(ClientLevel world, Effect fx, int divisor) {
        var random = RandomSource.create(~fx.seed);
        boolean strafe = fx.packet.kind() == Kind.STRAFE;
        boolean contact = strafe || fx.packet.kind() == Kind.BOMBLET;
        int count = strafe ? Mth.nextInt(random, 2, 4) : shortBoltCount(contact, random);
        double[] lobes = new double[2 + random.nextInt(2)];
        for (int i = 0; i < lobes.length; i++) lobes[i] = random.nextDouble() * Math.TAU;
        Vec3 center = fx.packet.center();
        for (int i = 0; i < count; i += divisor) {
            Vec3 root = contact ? blastRoot(center.add(0, .40, 0), random, .15, .38) : center;
            double angle = lobes[random.nextInt(lobes.length)] + random.nextGaussian() * .32;
            double elevation = Math.toRadians(contact ? Mth.nextDouble(random, 4, 74) : -Mth.nextDouble(random, 15, 84));
            double length = strafe ? Mth.nextDouble(random, 1, 4.2) : contact ? Mth.nextDouble(random, 1.4, 7.5) : Mth.nextDouble(random, 1.5, 4.5);
            double horizontal = Math.cos(elevation) * length;
            var end = root.add(Math.cos(angle) * horizontal, Math.sin(elevation) * length, Math.sin(angle) * horizontal);
            end = world.clip(new ClipContext(root, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE,
                    CollisionContext.empty())).getLocation();
            if (root.distanceToSqr(end) > .01)
                fx.bolts.add(strafe ? Bolt.strafe(root, end, random) : Bolt.cluster(root, end, contact, random));
        }
    }

    private static void explosion(ClientLevel world, Vec3 at) {
        world.addParticle(ParticleTypes.EXPLOSION, true, at.x, at.y, at.z, 0, 0, 0);
    }

    private static void airburstCloud(ClientLevel world, Vec3 center, int divisor) {
        var random = world.random;
        explosion(world, center);
        int pops = Mth.nextInt(random, 6, 9);
        for (int i = 0; i < pops; i += divisor) {
            explosion(world, center.add(Mth.nextDouble(random, -2, 2), Mth.nextDouble(random, -.9, .9),
                    Mth.nextDouble(random, -2, 2)));
        }
        int fires = Mth.nextInt(random, 3, 4);
        for (int i = 0; i < fires; i += divisor)
            cores(world, center, 1, Mth.nextDouble(random, 2, 3.2), Mth.nextInt(random, 5, 7), 1);
        int clouds = Mth.nextInt(random, 4, 5);
        for (int i = 0; i < clouds; i += divisor) {
            var offset = blastRoot(Vec3.ZERO, random, .35, 1.65);
            var cloud = puff(world, ModParticleTypes.BRIGHT_CLOUD.get(), center.add(offset), offset.scale(.17),
                    Mth.nextDouble(random, 1.6, 2.8), Mth.nextInt(random, 20, 32));
            if (cloud != null) {
                cloud.setColor(1, .98f, .96f);
                cloud.expandFrom(.72f, Mth.nextFloat(random, .30f, .44f));
                cloud.fastFadeIn(1.5f);
            }
        }
        int ring = Math.ceilDiv(Mth.nextInt(random, 20, 28), divisor);
        double phase = random.nextDouble() * Math.TAU;
        for (int i = 0; i < ring; i++) {
            double angle = phase + (i + Mth.nextDouble(random, -.27, .27)) * Math.TAU / ring;
            Vec3 radial = new Vec3(Math.cos(angle), 0, Math.sin(angle));
            var at = center.add(radial.scale(Mth.nextDouble(random, 2.4, 3.4))).add(0, Mth.nextDouble(random, -.24, .24), 0);
            var speed = radial.scale(Mth.nextDouble(random, .70, 1.50)).add(0, Mth.nextDouble(random, -.12, .12), 0);
            var puff = puff(world, ModParticleTypes.BRIGHT_CLOUD.get(), at, speed,
                    Mth.nextDouble(random, 1.3, 2.5), Mth.nextInt(random, 20, 32));
            if (puff != null) {
                puff.setColor(Mth.nextFloat(random, .97f, 1), Mth.nextFloat(random, .97f, .99f),
                        Mth.nextFloat(random, .96f, .99f));
                puff.expandFrom(.78f, Mth.nextFloat(random, .26f, .42f));
                puff.shockRing(Mth.nextFloat(random, .85f, .88f));
            }
        }
    }

    private static void mist(ClientLevel world, Vec3 at, int count, double radius, float opacity, int divisor) {
        var random = world.random;
        for (int i = 0; i < count; i += divisor) {
            var offset = new Vec3(random.nextDouble() - .5, random.nextDouble() * .35, random.nextDouble() - .5);
            var puff = puff(world, ModParticleTypes.BRIGHT_CLOUD.get(), at.add(offset.scale(radius)),
                    offset.scale(.20).add(0, .065, 0), radius * (.7 + random.nextDouble() * .5),
                    20 + random.nextInt(13));
            if (puff != null) {
                puff.setColor(.99f, .98f, .95f);
                puff.expandFrom(.42f, opacity);
            }
        }
    }

    private static void cores(ClientLevel world, Vec3 at, int count, double size, int life, int divisor) {
        var random = world.random;
        for (int i = 0; i < count; i += divisor) {
            var drift = new Vec3(random.nextDouble() - .5, random.nextDouble() * .4, random.nextDouble() - .5);
            var core = puff(world, ModParticleTypes.FUSION_FIRE.get(), at.add(drift.scale(size)),
                    drift.scale(.24), size, life);
            if (core != null) {
                core.expandFrom(.46f, 1);
                core.quickMist();
            }
        }
    }

    static void contacts(ClientLevel world, Effect fx, int age, int divisor) {
        for (var contact : fx.contacts) {
            if (contact.arrival <= fx.lastAge || contact.arrival > age) continue;
            var foot = contact.point.add(0, .12, 0);
            if (fx.firstContact == null || contact.arrival < fx.firstContact.arrival) fx.firstContact = contact;
            var tier = TacticalSparks.Tier.contact(world.random, (fx.boltContacts & 1L << contact.index) != 0);
            TacticalSparks.emit(world, contact.point, tier, divisor);
            if (contact.index % 5 == 0) mist(world, foot, 1, .58, .14f, divisor);
        }
    }

    private static ImpactParticle puff(ClientLevel level, SimpleParticleType type, Vec3 pos, Vec3 speed, double size, int life) {
        if (remainingBirths <= 0) return null;
        remainingBirths--;
        var puff = ImpactParticle.create(level, type, pos.x, pos.y, pos.z, speed.x, speed.y, speed.z);
        puff.configure(size, life, .042, -.016);
        puff.expandFrom(.60f, .95f);
        StrikeImpactVfx.track(puff);
        return puff;
    }

    static void draw(RenderLevelStageEvent event, float partial) {
        var eye = event.getCamera().getPosition();
        var pose = event.getPoseStack().last().pose();
        long now = Minecraft.getInstance().level.getGameTime();
        for (var fx : ACTIVE) {
            double age = now - fx.start + partial;
            if (fx.lastAge < 0 || age < 0 || fx.expired(age)) continue;
            var packet = fx.packet;
            var at = packet.center().subtract(eye);
            if (packet.kind() == Kind.RAIL) {
                ImpactGeometry.starburst(event, at.add(0, .32, 0), 4.5, Starburst.RAIL, fx.seed, age, 3.2);
                if (age >= 18) continue;
                var top = packet.points().getFirst().subtract(eye);
                float fade = (float)(1 - age / 18);
                ImpactGeometry.tracer(pose, top, at, .40 * fade, .055f, .16f, fade * .88f);
                ImpactGeometry.tracer(pose, top, at, .095 * fade, .90f, .94f, fade);
                continue;
            }
            boolean airburst = packet.kind() == Kind.AIRBURST;
            double variation = (fx.seed & 255) / 255.0;
            switch (packet.kind()) {
                case STRAFE -> ImpactGeometry.starburst(event, at.add(0, .16, 0), .65 + .30 * variation,
                        Starburst.CONTACT, fx.seed, age, 1.15);
                case BOMBLET -> ImpactGeometry.starburst(event, at.add(0, .20, 0), .9 + .4 * variation,
                        Starburst.CONTACT, fx.seed, age, 1.35);
                case AIRBURST -> ImpactGeometry.starburst(event, at, 6.8 + 2.7 * variation,
                        Starburst.AIRBURST_DOWN, fx.seed, age, 3.6);
                case DISPERSION -> ImpactGeometry.starburst(event, at, 2.4, Starburst.SKY, fx.seed, age, 3);
            }
            float gain = (float)ImpactFeedback.flashScale();
            for (var bolt : fx.bolts) ImpactGeometry.afterimage(pose, eye, bolt, age, gain);
            if (airburst) {
                for (var contact : fx.contacts) {
                    int i = contact.index;
                    double elapsed = age - contact.arrival;
                    if ((fx.boltContacts & 1L << i) != 0 && elapsed >= 0 && elapsed < 1.35)
                        ImpactGeometry.starburst(event, contact.point.subtract(eye).add(0, .32, 0),
                                1.1, Starburst.CONTACT, fx.seed ^ i * 127, elapsed, 1.35);
                }
            }
        }
    }
}
