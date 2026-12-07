package com.aeroseira.cbcstratagems.stratagem;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import io.netty.buffer.Unpooled;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.connection.ConnectionType;
import org.junit.jupiter.api.Test;

class VolleyCodecTest {
    private static StratagemFireEntry entryWithIntegerInterval() {
        return StratagemFireEntry.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString("""
                {"projectile_stack":{"id":"createbigcannons:solid_shot"},"shot_interval_ticks":20}
                """)).getOrThrow();
    }

    @Test
    void legacyIntegerIntervalAndLaunchDefaults() {
        var entry = entryWithIntegerInterval();
        assertEquals(20.0, entry.shotIntervalTicks());
        assertEquals(StratagemLaunchSpec.DEFAULT, entry.launch());
        var launch = StratagemLaunchSpec.CODEC.parse(JsonOps.INSTANCE, new JsonObject()).getOrThrow();
        assertEquals(StratagemMotionMode.BALLISTIC, launch.motionMode());
        assertTrue(launch.smokeTrail());
        assertFalse(launch.noRicochet());
        assertEquals(StratagemImpactEffect.DEFAULT, launch.impactEffect());
        assertEquals(Optional.empty(), launch.durabilityMass());
        assertEquals(Optional.empty(), launch.penetration());
        assertEquals(Optional.empty(), launch.toughness());
        assertEquals(StratagemOriginLock.NONE, launch.originLock());
        assertEquals(Optional.empty(), launch.fireSound());
        assertEquals(new JsonObject(), StratagemLaunchSpec.CODEC.encodeStart(JsonOps.INSTANCE, launch).getOrThrow());
        roundTrip(StratagemFireEntry.STREAM_CODEC, entry);
    }

    @Test
    void launchModifiersSurviveJsonNormalizationAndWire() {
        for (var mode : StratagemMotionMode.values()) {
            for (var effect : StratagemImpactEffect.values()) {
                var expected = new StratagemLaunchSpec(45, 1.5, 5, 0.25f, mode, false, true, effect);
                var json = JsonParser.parseString("""
                        {"spawn_height":45,"spawn_scatter":1.5,"power":5,"spread":0.25,
                         "motion_mode":"%s","smoke_trail":false,"no_ricochet":true,"impact_effect":"%s"}
                        """.formatted(mode.getSerializedName(), effect.getSerializedName()));
                assertEquals(expected, StratagemLaunchSpec.CODEC.parse(JsonOps.INSTANCE, json).getOrThrow().normalized());
                var encoded = StratagemLaunchSpec.CODEC.encodeStart(JsonOps.INSTANCE, expected).getOrThrow();
                assertEquals(expected, StratagemLaunchSpec.CODEC.parse(JsonOps.INSTANCE, encoded).getOrThrow());
                roundTrip(StratagemLaunchSpec.STREAM_CODEC, expected);
            }
        }
    }

    @Test
    void independentBallisticsOriginAndSoundRoundTrip() {
        var sounds = List.of(Optional.<ResourceLocation>empty(), Optional.of(ResourceLocation.parse("createbigcannons:fire_big_cannon")),
                Optional.of(ResourceLocation.parse("testpack:artillery/overhead")));
        for (var lock : StratagemOriginLock.values()) {
            for (var sound : sounds) {
                for (int mask = 0; mask < 8; mask++) {
                    var mass = (mask & 1) == 0 ? Optional.<Float>empty() : Optional.of(0F);
                    var penetration = (mask & 2) == 0 ? Optional.<Float>empty() : Optional.of(15.75F);
                    var toughness = (mask & 4) == 0 ? Optional.<Float>empty() : Optional.of(128F);
                    var expected = StratagemLaunchSpec.DEFAULT.withBallistics(mass, penetration, toughness)
                            .withIncomingSound(sound).withImpactSound(sound).withExplosionSound(sound).withOriginLock(lock).withFireSound(sound);
                    JsonObject json = new JsonObject();
                    mass.ifPresent(v -> json.addProperty("durability_mass", v));
                    penetration.ifPresent(v -> json.addProperty("penetration", v));
                    toughness.ifPresent(v -> json.addProperty("toughness", v));
                    if (lock != StratagemOriginLock.NONE) json.addProperty("origin_lock", lock.getSerializedName());
                    for (String field : List.of("fire_sound", "incoming_sound", "impact_sound", "explosion_sound"))
                        sound.ifPresent(id -> json.addProperty(field, id.toString()));
                    assertEquals(json, StratagemLaunchSpec.CODEC.encodeStart(JsonOps.INSTANCE, expected).getOrThrow());
                    assertEquals(expected, StratagemLaunchSpec.CODEC.parse(JsonOps.INSTANCE, json).getOrThrow());
                    roundTrip(StratagemLaunchSpec.STREAM_CODEC, expected);
                }
            }
        }
    }

    @Test
    void signedOffsetsAndExplicitZeroRoundTrip() {
        for (int fire : List.of(-400, -16, 0, 200)) {
            for (var incoming : List.of(Optional.<Integer>empty(), Optional.of(-400), Optional.of(0), Optional.of(200))) {
                var launch = StratagemLaunchSpec.DEFAULT.withSoundOffsets(fire, incoming).withFireSound(Optional.empty());
                var json = StratagemLaunchSpec.CODEC.encodeStart(JsonOps.INSTANCE, launch).getOrThrow().getAsJsonObject();
                assertEquals(fire != 0, json.has("fire_sound_offset_ticks"));
                assertEquals(incoming.isPresent(), json.has("incoming_sound_offset_ticks"));
                assertEquals(launch, StratagemLaunchSpec.CODEC.parse(JsonOps.INSTANCE, json).getOrThrow());
                roundTrip(StratagemLaunchSpec.STREAM_CODEC, launch);
            }
        }
    }

    @Test
    void invalidSoundIdsFailDecode() {
        for (String invalid : List.of("", ":fire", "pack:", "Bad:fire", "pack:bad sound", "pack:sound:extra")) {
            JsonObject json = new JsonObject();
            for (String field : List.of("fire_sound", "incoming_sound", "impact_sound", "explosion_sound")) {
                json.addProperty(field, invalid);
                assertTrue(StratagemLaunchSpec.CODEC.parse(JsonOps.INSTANCE, json).error().isPresent(), field);
                json.remove(field);
            }
        }
    }

    @Test
    void builtInDefinitionsDecodeWithTunedOriginLocks() throws IOException {
        var definitions = new java.util.ArrayList<StratagemDefinition>();
        for (var expected : BuiltInStratagem.ALL) {
            String name = expected.path();
            String path = "/data/cbc_stratagems/cbc_stratagems/stratagems/" + name + ".json";
            try (var stream = getClass().getResourceAsStream(path)) {
                assertNotNull(stream, path);
                var json = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8));
                var definition = StratagemDefinition.decode(ResourceLocation.fromNamespaceAndPath("cbc_stratagems", name), json).getOrThrow();
                definitions.add(definition);
                assertFalse(definition.firePlan().volleys().isEmpty(), name);
                definition.firePlan().volleys().forEach(entry -> assertEquals(expected.origin(), entry.launch().originLock(), name));
            }
        }
        assertEquals(List.of(), StratagemValidator.validateNoPrefixConflicts(definitions));
    }

    @Test
    void fractionalShotsShareDispatchTicksAndRetainExactPathSpacing() {
        for (int perTick : List.of(2, 4, 10)) {
            double interval = 1.0 / perTick;
            var entry = entryWithIntegerInterval().withTiming(3, perTick * 2, interval, 2, 5);
            var plan = new StratagemFirePlan(List.of(entry));
            var shots = StratagemFireSchedule.schedule(plan);
            assertEquals(perTick * 4, shots.size());
            var path = StratagemTargetingSpec.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString("""
                    {"type":"vector_path","end_offset_x":50,"path_speed":20}
                    """)).getOrThrow();
            for (var shot : shots) {
                int repeat = shot.order() / entry.shots();
                double elapsed = 5 * repeat + shot.shotIndex() * interval;
                assertEquals(3 + 5 * repeat + shot.shotIndex() / perTick, shot.fireTick());
                assertEquals(3 + elapsed, shot.exactFireTick(), 1e-12);
                assertEquals(elapsed, shot.elapsedVolleyTicks(), 1e-12);
                assertEquals(elapsed, path.vectorPathOffset(shot.shotIndex(), shot.shotCount(), shot.elapsedVolleyTicks()).x(), 1e-12);
            }
            assertEquals(10, StratagemFireSchedule.totalDurationTicks(plan));
            roundTrip(StratagemFireEntry.STREAM_CODEC, entry);
        }
    }

    private static <T> void roundTrip(StreamCodec<RegistryFriendlyByteBuf, T> codec, T value) {
        var buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY, ConnectionType.NEOFORGE);
        try {
            codec.encode(buf, value);
            assertEquals(value, codec.decode(buf));
            assertFalse(buf.isReadable());
        } finally {
            buf.release();
        }
    }
}
