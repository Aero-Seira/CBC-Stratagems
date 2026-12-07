package com.aeroseira.cbcstratagems.client.vfx;

import static org.junit.jupiter.api.Assertions.*;

import com.aeroseira.cbcstratagems.network.TacticalImpactPacket;
import io.netty.buffer.Unpooled;
import java.util.Collections;
import java.util.List;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.connection.ConnectionType;
import org.junit.jupiter.api.Test;

class TacticalImpactPacketTest {
    @Test
    void transmitsDelayedBurstsAndObliqueStreakEndpoints() {
        var center = new Vec3(-.25, 88.75, 5000);
        for (var kind : TacticalImpactPacket.Kind.values()) {
            var payload = new TacticalImpactPacket(kind, center, switch (kind) {
                case DISPERSION, BOMBLET, STRAFE -> List.of();
                case AIRBURST -> List.of(center.add(9,-12,5), center.add(-2,-3,4));
                case RAIL -> List.of(center.add(28,85,-22));
            }, kind == TacticalImpactPacket.Kind.BOMBLET ? 5 : 0, kind == TacticalImpactPacket.Kind.AIRBURST ? 2L : 0L,
                    kind == TacticalImpactPacket.Kind.AIRBURST ? 2L : 0L, java.util.Optional.of(net.minecraft.resources.ResourceLocation.parse("test:blast")));
            var buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY, ConnectionType.NEOFORGE);
            try {
                TacticalImpactPacket.CODEC.encode(buffer, payload);
                assertEquals(payload, TacticalImpactPacket.CODEC.decode(buffer));
                assertFalse(buffer.isReadable());
            } finally {
                buffer.release();
            }
        }
    }

    @Test
    void contactsUseThreeDimensionalDistanceAndRepeatableJitter() {
        var packet = new TacticalImpactPacket(TacticalImpactPacket.Kind.AIRBURST, Vec3.ZERO,
                List.of(new Vec3(25,-24,7), new Vec3(0,-35,0), new Vec3(0,-56,0),
                        new Vec3(120,-90,0), new Vec3(0,-160,0), new Vec3(0,-500,0)), 0, 63);
        var expected = List.of(java.util.Set.of(0), java.util.Set.of(0,1), java.util.Set.of(0,1),
                java.util.Set.of(1,2), java.util.Set.of(1,2), java.util.Set.of(3));
        for (int i = 0; i < expected.size(); i++) {
            var arrivals = new java.util.HashSet<Integer>();
            for (long start = 0; start < 128; start++) {
                int arrival = packet.contactArrival(i, start);
                assertEquals(arrival, packet.contactArrival(i, start));
                arrivals.add(arrival);
            }
            assertEquals(expected.get(i), arrivals);
        }
    }

    @Test
    void effectOutlivesTheLastConfirmedContactAtEveryParticleSetting() {
        var packet = new TacticalImpactPacket(TacticalImpactPacket.Kind.AIRBURST, Vec3.ZERO,
                List.of(new Vec3(0, -11, 0), new Vec3(0, -205, 0), new Vec3(0, -300, 0)), 0, 3);
        for (int divisor : List.of(1, 2, 4)) {
            var effect = new TacticalImpactVfx.Effect(packet, 122);
            effect.selectContacts(divisor);
            int expiry = Math.max(20, packet.contactArrival(1, 122) + 14);
            assertFalse(effect.expired(expiry - .01));
            assertTrue(effect.expired(expiry));
        }
    }

    @Test
    void airburstKeepsOneSegmentAnywhereOnEachConfirmedRay() {
        var points = java.util.stream.IntStream.range(0, 52)
                .mapToObj(i -> new Vec3(i, i == 31 ? -18 : -56, i % 3)).toList();
        long entity = 1L << 31;
        long mask = ((1L << 52) - 1) & ~1L;
        var packet = new TacticalImpactPacket(TacticalImpactPacket.Kind.AIRBURST, Vec3.ZERO, points, 0, mask,
                entity, java.util.Optional.empty());
        var counts = new java.util.TreeSet<Integer>();
        var priorityCounts = new java.util.TreeSet<Integer>();
        var expectedFifths = java.util.Set.of(0, 1, 2, 3, 4);
        var priorityFifths = new java.util.HashSet<Integer>();
        var ordinaryFifths = new java.util.HashSet<Integer>();
        var fractions = new java.util.DoubleSummaryStatistics();
        for (int divisor : List.of(1, 2, 4)) {
            for (int start = 0; start < 160; start++) {
                var effect = new TacticalImpactVfx.Effect(packet, start);
                effect.selectContacts(divisor);
                int count = effect.bolts.size();
                assertTrue(count >= 4 && count <= Math.max(4, 10 / divisor));
                if (divisor == 1) counts.add(count);
                assertEquals(entity, effect.boltContacts & entity);
                int priorityCount = Long.bitCount(effect.boltContacts);
                assertTrue(priorityCount >= 2 && priorityCount <= 4);
                priorityCounts.add(priorityCount);
                long selected = 0;
                var widthsByLength = new java.util.TreeMap<Double, Double>();
                for (var beam : effect.bolts) {
                    int index = points.indexOf(beam.to());
                    assertTrue(index >= 0, "The candidate ray must reach its actual contact");
                    long bit = 1L << index;
                    assertTrue((mask & bit) != 0 && (selected & bit) == 0);
                    selected |= bit;
                    assertTrue(beam.from().length() >= .35 && beam.from().length() <= .90);
                    assertEquals(1, beam.dashes().size());
                    var dash = beam.dashes().getFirst();
                    double fraction = dash.end() - dash.start();
                    assertTrue(0 <= dash.start() && dash.start() < dash.end() && dash.end() <= 1);
                    assertTrue(fraction >= .08 && fraction <= .42);
                    fractions.accept(fraction);
                    int fifth = (int) (5 * (dash.start() + dash.end()) / 2);
                    ((effect.boltContacts & bit) != 0 ? priorityFifths : ordinaryFifths).add(fifth);
                    var axis = points.get(index).subtract(beam.from());
                    var a = beam.from().lerp(beam.to(), dash.start());
                    var b = beam.from().lerp(beam.to(), dash.end());
                    assertEquals(0, a.subtract(beam.from()).cross(axis).length(), 1e-9);
                    assertEquals(0, b.subtract(beam.from()).cross(axis).length(), 1e-9);
                    widthsByLength.put(a.distanceTo(b), beam.core());
                    assertEquals(0, beam.halo());
                    assertEquals(0, beam.shears());
                    assertEquals(0, beam.arrival());
                    assertEquals(.50, beam.hold());
                    double scale = (beam.core() - .014) / (.052 - .014);
                    assertEquals(1.1 + scale * (2.1 - 1.1), beam.end(), 1e-12);
                }
                assertEquals(0L, effect.boltContacts & ~selected);
                double min = widthsByLength.firstKey(), max = widthsByLength.lastKey();
                double previous = 0;
                for (var entry : widthsByLength.entrySet()) {
                    double width = entry.getValue();
                    assertTrue(width >= .014 && width <= .052 && width > previous);
                    assertEquals(.014 + (.052 - .014) * (entry.getKey() - min) / (max - min), width, 1e-12);
                    previous = width;
                }
            }
        }
        assertTrue(fractions.getMin() < .09 && fractions.getMax() > .41);
        assertEquals(expectedFifths, priorityFifths);
        assertEquals(expectedFifths, ordinaryFifths);
        assertEquals(java.util.Set.of(2, 3, 4), priorityCounts);
        assertEquals(java.util.Set.of(4, 5, 6, 7, 8, 9, 10), counts);
    }

    @Test
    void clippedClusterBeamsGetThinnerAndUseTheFullCountRange() {
        var random = net.minecraft.util.RandomSource.create(218);
        for (boolean bomblet : List.of(true, false)) {
            double lastCore = 0, lastHalo = 0;
            for (double length = .1; length < (bomblet ? 7.5 : 4.5); length += .1) {
                var beam = TacticalImpactVfx.Bolt.cluster(Vec3.ZERO, new Vec3(length, 0, 0), bomblet, random);
                assertTrue(beam.core() > lastCore && beam.halo() > lastHalo);
                assertTrue(beam.arrival() >= .12 && beam.arrival() <= .22);
                assertTrue(beam.end() >= 1.2 && beam.end() <= 2.3);
                lastCore = beam.core();
                lastHalo = beam.halo();
            }
        }
        var counts = new java.util.TreeSet<Integer>();
        for (int i = 0; i < 200; i++) counts.add(TacticalImpactVfx.shortBoltCount(true, random));
        assertEquals(java.util.Set.of(2, 3, 4, 5), counts);
        for (double length : List.of(1.4, 7.5)) {
            var beam = TacticalImpactVfx.Bolt.cluster(Vec3.ZERO, new Vec3(length, 0, 0), true, random);
            assertEquals(length == 1.4 ? .055 : .36, beam.core(), 1e-9);
            assertEquals(length == 1.4 ? .16 : 1.05, beam.halo(), 1e-9);
        }
    }

    @Test
    void airburstContactLeavesOnlyTheOriginalSkyRaysAndStartsOneGroundWave() {
        var world = org.mockito.Mockito.mock(net.minecraft.client.multiplayer.ClientLevel.class);
        var packet = new TacticalImpactPacket(TacticalImpactPacket.Kind.AIRBURST, new Vec3(0, 56, 0),
                List.of(Vec3.ZERO, new Vec3(3, 0, 0)), 0, 2);
        var effect = new TacticalImpactVfx.Effect(packet, 31);
        effect.selectContacts(1);
        var sky = List.copyOf(effect.bolts);
        assertEquals(1, sky.size());
        assertEquals(.052, sky.getFirst().core(), 1e-12);
        int arrival = packet.contactArrival(1, 31);
        var point = packet.points().get(1);
        assertEquals(0, effect.groundWave(point, arrival));
        try (var sparks = org.mockito.Mockito.mockStatic(TacticalSparks.class)) {
            TacticalImpactVfx.contacts(world, effect, arrival, 1);
            sparks.verify(() -> TacticalSparks.emit(world, point, TacticalSparks.Tier.BOLT, 1));
        }
        org.mockito.Mockito.verifyNoInteractions(world);
        assertEquals(sky, effect.bolts);
        assertEquals(1, effect.groundWave(point, arrival));
        assertEquals(.5 / Math.E, effect.groundWave(point.add(30, 0, 0), arrival + 4), 1e-12);
    }

    @Test
    void nonBoltContactWeightsAndBoltPriority() {
        var random = net.minecraft.util.RandomSource.create(196);
        var counts = new java.util.EnumMap<TacticalSparks.Tier, Integer>(TacticalSparks.Tier.class);
        for (int i = 0; i < 20000; i++) counts.merge(TacticalSparks.Tier.contact(random, false), 1, Integer::sum);
        assertEquals(4, counts.size());
        assertEquals(.18, counts.get(TacticalSparks.Tier.HEAVY) / 20000d, .015);
        assertEquals(.42, counts.get(TacticalSparks.Tier.MEDIUM) / 20000d, .015);
        assertEquals(.22, counts.get(TacticalSparks.Tier.LOW) / 20000d, .015);
        assertEquals(.18, counts.get(TacticalSparks.Tier.SKIP) / 20000d, .015);
        assertEquals(TacticalSparks.Tier.BOLT, TacticalSparks.Tier.contact(random, true));
        assertEquals(0, TacticalSparks.Tier.SKIP.sample(random).count());
    }

    @Test
    void bombletCountsFavorSmallSpraysAndStillProduceDenseBursts() {
        var random = net.minecraft.util.RandomSource.create(714);
        var counts = new java.util.IntSummaryStatistics();
        int dense = 0;
        for (int i = 0; i < 10000; i++) {
            int count = TacticalSparks.Tier.BOMBLET.sampleCount(random);
            counts.accept(count);
            if (count >= 30) dense++;
        }
        assertEquals(5, counts.getMin());
        assertEquals(42, counts.getMax());
        assertEquals(14.1, counts.getAverage(), .5);
        assertTrue(dense > 1000 && dense < 1600);
    }

    @Test
    void nativeSparkBurstsVaryAcrossSitesAndStayCohesiveWithinEachSite() {
        var random = net.minecraft.util.RandomSource.create(1986);
        record Range(TacticalSparks.Tier tier, int minCount, int maxCount, double minSpeed, double maxSpeed,
                     int minTilt, int maxTilt) {}
        for (var range : List.of(new Range(TacticalSparks.Tier.BOLT, 18, 40, 1.6, 3.2, 4, 60),
                new Range(TacticalSparks.Tier.HEAVY, 16, 36, 1.5, 3.1, 4, 60),
                new Range(TacticalSparks.Tier.MEDIUM, 5, 15, .85, 1.95, 4, 60),
                new Range(TacticalSparks.Tier.LOW, 2, 5, .45, 1.10, 4, 60),
                new Range(TacticalSparks.Tier.STRAFE, 6, 24, .85, 2.8, 6, 58),
                new Range(TacticalSparks.Tier.BOMBLET, 5, 42, .75, 3.2, 6, 58),
                new Range(TacticalSparks.Tier.RAIL, 30, 46, 1.9, 3.2, 4, 22))) {
            var counts = new java.util.TreeSet<Integer>();
            var headings = new java.util.HashSet<Integer>();
            var speeds = new java.util.DoubleSummaryStatistics();
            var tilts = new java.util.DoubleSummaryStatistics();
            for (int i = 0; i < 2048; i++) {
                var burst = range.tier.sample(random);
                counts.add(burst.count());
                speeds.accept(burst.speed());
                var axis = burst.axis();
                tilts.accept(Math.toDegrees(Math.acos(axis.y)));
                headings.add((int) Math.floor(Math.atan2(axis.z, axis.x) * 8 / Math.TAU));
                assertEquals(1, axis.length(), 1e-12);
                assertTrue(burst.cone() >= .16 && burst.cone() <= .38);
                assertTrue(burst.green() >= .96f && burst.green() <= 1);
                assertTrue(burst.blue() >= .89f && burst.blue() <= .98f);
                for (int j = 0; j < burst.count(); j++) {
                    var v = burst.velocity(random);
                    assertTrue(v.y >= .08);
                    assertTrue(v.normalize().dot(axis) > .85);
                    double ratio = v.length() / burst.speed();
                    assertTrue(ratio >= .74 && ratio <= 1.24);
                    for (float base : new float[]{burst.green(), burst.blue()}) {
                        float channel = TacticalSparks.Burst.jitter(base, random);
                        assertTrue(channel <= 1 && Math.abs(channel - base) <= .015001f);
                    }
                }
            }
            assertEquals(range.minCount, counts.first());
            assertEquals(range.maxCount, counts.last());
            assertEquals(8, headings.size());
            assertTrue(speeds.getMin() >= range.minSpeed && speeds.getMax() <= range.maxSpeed);
            assertEquals(range.minSpeed, speeds.getMin(), .02);
            assertEquals(range.maxSpeed, speeds.getMax(), .02);
            assertTrue(tilts.getMin() >= range.minTilt && tilts.getMax() <= range.maxTilt);
            assertEquals(range.minTilt, tilts.getMin(), .3);
            assertEquals(range.maxTilt, tilts.getMax(), .3);
        }
    }

    @Test
    void strafeWidthsFollowClippedLengthAndOnlyLongStreaksHaveShears() {
        var random = net.minecraft.util.RandomSource.create(903);
        double core = 0, halo = 0;
        int shears = 0;
        for (int i = 1; i <= 420; i++) {
            double length = i / 100.0;
            var bolt = TacticalImpactVfx.Bolt.strafe(Vec3.ZERO, new Vec3(length, 0, 0), random);
            assertTrue(bolt.core() > core && bolt.halo() > halo);
            core = bolt.core();
            halo = bolt.halo();
            assertTrue(bolt.dashes().isEmpty());
            assertTrue(bolt.shears() == 0 || bolt.shears() == 1 && length > 2.76);
            shears += bolt.shears();
            if (i == 100) {
                assertEquals(.035, core, 1e-8);
                assertEquals(.10, halo, 1e-8);
            }
        }
        assertEquals(.20, core, 1e-8);
        assertEquals(.58, halo, 1e-8);
        assertTrue(shears > 0 && shears < 100);
    }

    @Test
    void boundsGeometryAndPreviewDelay() {
        assertThrows(IllegalArgumentException.class, () -> new TacticalImpactPacket(TacticalImpactPacket.Kind.RAIL,
                Vec3.ZERO, List.of(), 0));
        assertThrows(IllegalArgumentException.class, () -> new TacticalImpactPacket(TacticalImpactPacket.Kind.AIRBURST,
                Vec3.ZERO, Collections.nCopies(65, Vec3.ZERO), 0));
        assertThrows(IllegalArgumentException.class, () -> new TacticalImpactPacket(TacticalImpactPacket.Kind.BOMBLET,
                Vec3.ZERO, List.of(), 17));
    }
}
