package com.aeroseira.cbcstratagems.client.vfx;

import com.aeroseira.cbcstratagems.network.ClientboundStratagemImpactFxPacket;
import com.aeroseira.cbcstratagems.registry.ModParticleTypes;
import com.aeroseira.cbcstratagems.stratagem.StrikeImpactVfxPreset;
import com.aeroseira.cbcstratagems.stratagem.StrikeWaveMath;
import java.util.ArrayList;
import java.util.List;
import java.util.SplittableRandom;
import com.aeroseira.cbcstratagems.stratagem.StrikeGroundContact;
import java.util.Map;
import net.minecraft.SharedConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientChunkCache;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.ParticleEngine;
import net.minecraft.client.particle.SpriteSet;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.Registry;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.loading.LoadingModList;
import net.neoforged.neoforge.client.event.RegisterParticleProvidersEvent;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.anyInt;
import static org.mockito.Mockito.atMost;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

class ImpactPlumeTest {
    @BeforeAll
    static void bootstrapParticles() {
        SharedConstants.tryDetectVersion();
        LoadingModList.of(List.of(), List.of(), List.of(), List.of(), Map.of());
        Bootstrap.bootStrap();
        var types = BuiltInRegistries.PARTICLE_TYPE;
        ((MappedRegistry<?>) types).unfreeze();
        try {
            for (var holder : ModParticleTypes.TYPES.getEntries()) {
                Registry.register(types, holder.getId(), new SimpleParticleType(false));
            }
        } finally {
            types.freeze();
        }
        // Bind the normal providers to a headless sprite set.
        var sprites = mock(SpriteSet.class);
        var event = mock(RegisterParticleProvidersEvent.class);
        doAnswer(call -> call.<ParticleEngine.SpriteParticleRegistration<?>>getArgument(1).create(sprites))
                .when(event).registerSpriteSet(any(), any());
        ImpactParticle.register(event);
    }

    @ParameterizedTest
    @CsvSource({"HEAVY, false", "HEAVY, true", "SUPER_HEAVY, false", "SUPER_HEAVY, true"})
    void zeroTrailsLeaveTheParticleBudgetForThePlume(StrikeImpactVfxPreset preset, boolean grounded) {
        var mc = client();

        // Seed 4 draws zero trails for both conventional presets.
        var packet = new ClientboundStratagemImpactFxPacket(0, 64, 0, preset.intensity, preset, 0, 4, 1, 1, grounded ? 0 : Float.POSITIVE_INFINITY);
        var plume = new ImpactPlume(packet, mc);
        assertEquals(0, plume.variation.trailCount);
        assertEquals(grounded ? 1 : 0, plume.fireballCoupling);
        // Count real particle births without adding them to the global renderer.
        try (var renderer = mockStatic(StrikeImpactVfx.class)) {
            for (int age = 0; age <= plume.duration; age++) {
                plume.age = age;
                int qualityDivisor = 1 << (age % 3);
                int requested = plume.demand(qualityDivisor, Vec3.ZERO);
                assertTrue(requested >= 0);
                plume.emit(0);
                renderer.verifyNoInteractions();
                int grant = age % 2 == 0 ? requested : requested / 2;
                plume.emit(grant);
                if (age == 0) renderer.verify(() -> StrikeImpactVfx.track(any()), atLeastOnce());
                renderer.verify(() -> StrikeImpactVfx.track(any()), atMost(grant));
                renderer.clearInvocations();
            }
        }
    }

    @ParameterizedTest
    @EnumSource(StrikeImpactVfxPreset.class)
    void surfaceAndHighAirburstsAllocateFullAndZeroDebris(StrikeImpactVfxPreset preset) {
        var mc = client();
        try (var trails = mockConstruction(ImpactTrail.class)) {
            for (boolean grounded : new boolean[] {false, true}) {
                var packet = new ClientboundStratagemImpactFxPacket(0, 64, 0, preset.intensity, preset, 0, 0, 1, 1, grounded ? 0 : Float.POSITIVE_INFINITY);
                var fx = new ImpactPlume(packet, mc);
                assertTrue(fx.variation.trailCount > 0);
                assertEquals(grounded ? fx.variation.trailCount : 0, trails.constructed().size());
            }
        }
    }

    private static ImpactPlume atClearance(Minecraft mc, StrikeImpactVfxPreset preset, float clearance) {
        return new ImpactPlume(new ClientboundStratagemImpactFxPacket(
                0, 164, 0, preset.intensity, preset, 0, 0, 1, 1, clearance), mc);
    }

    @ParameterizedTest
    @EnumSource(StrikeImpactVfxPreset.class)
    void ignitionClearanceControlsTheWholePlume(StrikeImpactVfxPreset preset) {
        var mc = client();
        double lastFire = 1, lastDust = 1, lastMach = 1, lastHeight = 0, lastBottom = Double.POSITIVE_INFINITY;
        int lastTrails = Integer.MAX_VALUE, lastArrival = 0;
        try (var trails = mockConstruction(ImpactTrail.class)) {
            for (float h : new float[]{0, 10, 20, 35, 60, 100, 160, Float.POSITIVE_INFINITY}) {
                int before = trails.constructed().size();
                var fx = atClearance(mc, preset, h);
                int count = trails.constructed().size() - before;
                var dims = fx.variation.dimensions;
                double verticalRadius = preset == StrikeImpactVfxPreset.FISSION ? 28
                        : preset == StrikeImpactVfxPreset.FUSION ? 38 : preset.radius;
                double fireReach = preset.nuclear() ? 1.25 * verticalRadius * dims.width() : 1.4 * fx.radius;
                double dustReach = dims.groundRing(preset, 1) * (preset.nuclear() ? 1.22 : 1.8);
                assertEquals(1 - StrikeWaveMath.smooth(h / fireReach), fx.fireballCoupling, 1e-12);
                assertEquals(1 - StrikeWaveMath.smooth(h / dustReach), fx.dustCoupling, 1e-12);
                assertEquals(preset.nuclear() ? 1 - StrikeWaveMath.smooth(h / fx.shockRange) : 0, fx.machCoupling);
                assertTrue(fx.fireballCoupling <= lastFire && fx.dustCoupling <= lastDust && fx.machCoupling <= lastMach);
                assertEquals(Math.round(fx.variation.trailCount * Math.max(0, (fx.fireballCoupling - .05) / .95)), count);
                assertTrue(count <= lastTrails);
                double height = fx.height(), lift = fx.fireballHeight(0);
                assertEquals(preset.height * dims.height() * (1.20 - .20 * fx.fireballCoupling), height, 1e-10);
                assertEquals(.28 * fx.fireballCoupling * verticalRadius * dims.height(), lift, 1e-10);
                double bottom = fx.fireballY(lift, fx.radius, fx.fireballLowerFactor());
                assertEquals(Math.max(.35 - h, lift + (-1 + .58 * fx.fireballCoupling) * verticalRadius * dims.width()),
                        bottom, 1e-10);
                assertTrue(height >= lastHeight && bottom <= lastBottom);
                int arrival = Integer.MAX_VALUE;
                for (int t = 0; t <= fx.duration; t++) {
                    double front = fx.front(t);
                    double weight = fx.groundDustWeight(t);
                    assertTrue(Double.isFinite(front) && front >= 0 && weight >= 0 && weight <= fx.dustCoupling);
                    if (weight == 0) assertEquals(0, front);
                    else {
                        assertTrue(front > 0);
                        arrival = Math.min(t, arrival);
                    }
                }
                assertEquals(fx.dustCoupling == 0, arrival == Integer.MAX_VALUE);
                assertTrue(arrival >= lastArrival);
                if (h == 60 && preset.nuclear()) {
                    assertEquals(0, fx.fireballCoupling);
                    assertTrue(fx.dustCoupling > 0 && fx.machCoupling > 0 && arrival > 1);
                }
                // Demand runs throughout excavation. Its live floor samples cannot change ignition geometry.
                for (int t : new int[]{0, 8, 40, fx.duration}) {
                    fx.age = t;
                    fx.demand(1, Vec3.ZERO);
                    assertEquals(height, fx.height());
                    assertEquals(lift, fx.fireballHeight(0));
                }
                lastFire = fx.fireballCoupling;
                lastDust = fx.dustCoupling;
                lastMach = fx.machCoupling;
                lastTrails = count;
                lastHeight = height;
                lastBottom = bottom;
                lastArrival = arrival;
            }
        }
    }

    @Test
    void superHeavyAirburstUsesExpandedPlumeDimensions() {
        var mc = client();
        var preset = StrikeImpactVfxPreset.SUPER_HEAVY;
        var surface = atClearance(mc, preset, 0);
        var dims = surface.variation.dimensions;
        double radius = 20 * dims.width(), ring = 68 * dims.ringScale();
        assertEquals(radius, surface.radius);
        assertEquals(ring, surface.front(surface.duration), 1e-10);
        assertEquals(58 * dims.height(), surface.height());
        assertEquals(18 * dims.width(), surface.crownRadius(1));

        // Both smooth falloffs reach half strength halfway to their varied cutoff.
        var low = atClearance(mc, preset, (float) (.5 * 1.4 * radius));
        var high = atClearance(mc, preset, (float) (.5 * 1.8 * ring));
        assertEquals(.5, low.fireballCoupling, 1e-6);
        assertEquals(.5, high.dustCoupling, 1e-6);
        assertEquals(0, high.fireballCoupling);
        assertEquals(Math.sqrt(.75) * ring, high.front(high.duration), 1e-5);
    }

    @Test
    void previewSamplesOnceAndDustWaitsForTheSphericalFront() {
        var mc = client();
        var preset = StrikeImpactVfxPreset.FISSION;
        try (var terrain = mockStatic(StrikeGroundContact.class); var trails = mockConstruction(ImpactTrail.class)) {
            terrain.when(() -> StrikeGroundContact.clearance(any(), any(), org.mockito.ArgumentMatchers.anyDouble()))
                    .thenReturn(60d, 120d);
            var fx = atClearance(mc, preset, Float.NaN);
            double ring = fx.variation.dimensions.groundRing(preset, 1);
            int first = 0;
            while (StrikeWaveMath.sustainedRadius(first, ring * 1.22, ring, fx.waveTicks()) <= 60) {
                fx.age = first++;
                fx.demand(1, Vec3.ZERO);
                assertEquals(0, fx.groundRequests);
                assertEquals(0, fx.groundDustWeight(fx.age));
                assertEquals(0, fx.front(fx.age));
            }
            double wave = StrikeWaveMath.sustainedRadius(first, ring * 1.22, ring, fx.waveTicks());
            double skirt = StrikeWaveMath.nuclearDustFront(first, ring, fx.waveTicks());
            assertEquals(skirt * Math.sqrt(1 - 3600 / (wave * wave)), fx.front(first), 1e-10);
            assertTrue(fx.groundDustWeight(first) > 0 && fx.groundDustWeight(first) < fx.dustCoupling);
            fx.age = first + 20;
            fx.demand(1, fx.pos);
            assertTrue(fx.groundRequests > 0);
            assertEquals(60, fx.ground.clearance);
            terrain.verify(() -> StrikeGroundContact.clearance(any(), any(), org.mockito.ArgumentMatchers.anyDouble()));
        }
    }

    @Test
    void nearbySlopeCannotStartTheStemOrSkirtOnAnUnreachedValleyFloor() {
        var mc = client();
        try (var terrain = mockStatic(StrikeGroundContact.class); var renderer = mockStatic(StrikeImpactVfx.class)) {
            // A ledge was ten blocks away at ignition. The ground under the plume is 80 below it.
            terrain.when(() -> StrikeGroundContact.surface(any(), anyInt(), anyInt(), anyInt(), any()))
                    .thenReturn(84d);
            var fx = atClearance(mc, StrikeImpactVfxPreset.FISSION, 10);
            fx.age = 5;
            assertTrue(fx.groundDustWeight(fx.age) > 0);
            for (int i = 0; i < 6; i++) fx.emitGround();
            renderer.verifyNoInteractions();
            fx.age = 80;
            for (int i = 0; i < 6; i++) fx.emitGround();
            renderer.verify(() -> StrikeImpactVfx.track(any()), org.mockito.Mockito.times(6));
        }
    }

    @Test
    void machFootprintBeginsAtTouchdownAndFollowsTheLiveFloor() {
        var mc = client();
        var origin = new Vec3(0, 164, 0);
        var ground = new ImpactGround(mc.level, origin, 60, 145);
        try (var terrain = mockStatic(StrikeGroundContact.class)) {
            terrain.when(() -> StrikeGroundContact.surface(any(), anyInt(), anyInt(), anyInt(), any()))
                    .thenReturn(104d);
            assertTrue(Double.isNaN(ground.machRadius(0, 59.9)));
            assertEquals(0, ground.machRadius(0, 60));
            assertEquals(11, ground.machRadius(0, 61), 1e-10);
            // Excavation drops the floor by 20 blocks after ignition.
            terrain.when(() -> StrikeGroundContact.surface(any(), anyInt(), anyInt(), anyInt(), any()))
                    .thenReturn(84d);
            when(mc.level.getGameTime()).thenReturn(1L);
            assertTrue(Double.isNaN(ground.machRadius(0, 79)));
            assertEquals(60, ground.machRadius(0, 100), .02);
            assertEquals(60, ground.clearance);
        }
    }

    @Test
    void airburstFalloutHitsLiveTerrainAfterDrifting() {
        var mc = client();
        var fx = atClearance(mc, StrikeImpactVfxPreset.FISSION, Float.POSITIVE_INFINITY);
        try (var terrain = mockStatic(StrikeGroundContact.class); var renderer = mockStatic(StrikeImpactVfx.class)) {
            // The floor rises to the next block boundary below the lowest falling particle.
            var floor = new java.util.concurrent.atomic.AtomicInteger(32);
            terrain.when(() -> StrikeGroundContact.surface(any(), anyInt(), anyInt(), anyInt(), any()))
                    .thenAnswer(call -> Math.min((double) floor.get(), 1.0 + call.<Integer>getArgument(3)));
            var births = new ArrayList<ImpactParticle>();
            renderer.when(() -> StrikeImpactVfx.track(any())).thenAnswer(call -> births.add(call.getArgument(0)));
            fx.age = fx.duration / 2;
            var rain = new ImpactFireRain(new SplittableRandom(86));
            for (int i = 0; i < 24; i++) rain.emit(fx);
            assertEquals(24, births.size());
            births.forEach(ImpactParticle::tick);
            assertTrue(births.stream().allMatch(ImpactParticle::isAlive));
            double lowest = births.stream().mapToDouble(p -> p.getPos().y).min().orElseThrow();
            floor.set((int) Math.floor(lowest) - 1);
            for (int t = 1; t <= 20; t++) {
                when(mc.level.getGameTime()).thenReturn((long) t);
                births.stream().filter(ImpactParticle::isAlive).forEach(ImpactParticle::tick);
                assertTrue(births.stream().filter(ImpactParticle::isAlive).allMatch(p -> p.getPos().y > floor.get()));
            }
            assertTrue(births.stream().anyMatch(p -> !p.isAlive() && p.getPos().y <= floor.get()));
        }
    }

    private static Minecraft client() {
        var mc = mock(Minecraft.class);
        mc.player = mock(LocalPlayer.class);
        when(mc.player.getEyePosition()).thenReturn(Vec3.ZERO);
        mc.level = mock(ClientLevel.class);
        var chunks = mock(ClientChunkCache.class);
        when(mc.level.getChunkSource()).thenReturn(chunks);
        return mc;
    }

    private static ImpactPlume plume(Minecraft mc, StrikeImpactVfxPreset preset) {
        return new ImpactPlume(new ClientboundStratagemImpactFxPacket(
                0, 64, 0, preset.intensity, preset, 0, 4, 1, 1, 0), mc);
    }

    private record Birth(Vec3 position, float width, int life) {}

    @ParameterizedTest
    @EnumSource(value = ImpactVariation.Role.class, names = {"LANDING", "OUTWARD", "STEEP"})
    void conventionalDebrisHasIdenticalFlightAndWake(ImpactVariation.Role role) {
        var mc = client();
        var gun = plume(mc, StrikeImpactVfxPreset.HEAVY);
        var bomb = plume(mc, StrikeImpactVfxPreset.SUPER_HEAVY);
        var slot = new ImpactVariation.TrailSlot(role, 0, 0, 1);
        try (var terrain = mockStatic(StrikeGroundContact.class);
                var renderer = mockStatic(StrikeImpactVfx.class)) {
            terrain.when(() -> StrikeGroundContact.surface(any(), anyInt(), anyInt(), anyInt(), any())).thenReturn(64d);
            var births = new ArrayList<ImpactParticle>();
            renderer.when(() -> StrikeImpactVfx.track(any())).thenAnswer(call -> births.add(call.getArgument(0)));
            List<Birth> reference = null;
            for (var plume : List.of(gun, bomb)) {
                var rng = new SplittableRandom(822);
                var trail = new ImpactTrail(0, slot, plume, rng);
                var flight = new ArrayList<Birth>();
                for (int t = 0; t <= 60; t++) {
                    plume.age = t;
                    if (!trail.active(plume)) continue;
                    for (int pass = 0; pass < trail.steps(t); pass++) trail.shed(plume, rng, pass);
                    for (var puff : births) {
                        puff.tick();
                        flight.add(new Birth(puff.getPos(), puff.getQuadSize(1), puff.getLifetime()));
                    }
                    births.clear();
                }
                assertTrue(flight.size() >= 8);
                if (reference != null) assertEquals(reference, flight);
                reference = flight;
            }
        }
        assertTrue(bomb.initialGlareRadius() / bomb.radius > 1.8 * gun.initialGlareRadius() / gun.radius);
        assertTrue(bomb.front(4) / bomb.preset.ring > 1.5 * gun.front(4) / gun.preset.ring);
    }

    @ParameterizedTest
    @EnumSource(value = StrikeImpactVfxPreset.class, names = {"FISSION", "FUSION"})
    void twoClientsRecoverTheServerShockCrossing(StrikeImpactVfxPreset preset) {
        long seed = 1791, emission = 530;
        double scale = .8;
        var dims = StrikeWaveMath.Variation.sample(preset, new SplittableRandom(seed));
        double range = dims.shockRange(preset, scale);
        assertEquals((preset == StrikeImpactVfxPreset.FISSION ? 145 : 200) * dims.ringScale() * scale, range);
        Vec3 eye = new Vec3(range * .88, 65.62, 0);
        var packet = new ClientboundStratagemImpactFxPacket(0, 64, 0, preset.intensity, preset,
                emission, seed, scale, 9, 0);
        int crossing = 0;
        while (StrikeWaveMath.shockRadius(crossing, range, StrikeWaveMath.machExcess(preset))
                < eye.distanceTo(new Vec3(0, 64, 0))) crossing++;
        for (int delay : new int[] {0, crossing + 3}) {
            var mc = client();
            when(mc.player.getEyePosition()).thenReturn(eye);
            when(mc.level.getGameTime()).thenReturn(emission + delay);
            var fx = new ImpactPlume(packet, mc);
            assertEquals(range, fx.shockRange);
            for (int t = delay + 1; t <= crossing; t++) {
                when(mc.level.getGameTime()).thenReturn(emission + t);
                fx.age = fx.syncedAge();
                fx.checkArrival(t == crossing ? eye.add(6, 0, 0) : eye, t);
            }
            if (delay == 0) {
                assertEquals(Integer.MAX_VALUE, fx.arrivalTick);
                StrikeImpactVfx.active.add(fx);
                try (var audio = mockStatic(ImpactFeedback.class)) {
                    StrikeImpactVfx.arrival(new com.aeroseira.cbcstratagems.network.BlastArrivalPacket(10, crossing + 1));
                    assertEquals(Integer.MAX_VALUE, fx.arrivalTick);
                    StrikeImpactVfx.arrival(new com.aeroseira.cbcstratagems.network.BlastArrivalPacket(9, crossing));
                    audio.verify(() -> ImpactFeedback.arrivalSound(fx));
                } finally {
                    StrikeImpactVfx.active.remove(fx);
                }
            }
            assertEquals(crossing, fx.arrivalTick);
        }
    }

    @Test
    void fusionFireFlipbookStaysLuminousThroughBurnout() throws Exception {
        for (int frame = 0; frame < 10; frame++) {
            var path = "/assets/cbc_stratagems/textures/particle/impact_fusion_fire_" + frame + ".png";
            try (var stream = ImpactPlumeTest.class.getResourceAsStream(path)) {
                var image = javax.imageio.ImageIO.read(stream);
                int opaque = 0;
                for (int rgb : image.getRGB(0, 0, image.getWidth(), image.getHeight(), null, 0, image.getWidth())) {
                    if ((rgb >>> 24) == 0) continue;
                    opaque++;
                    int red = rgb >> 16 & 255, green = rgb >> 8 & 255, blue = rgb & 255;
                    assertTrue(green >= 180 && blue >= 164 && red - blue <= 68, "fusion frame " + frame);
                }
                assertTrue(opaque > 0);
            }
        }
    }
}
