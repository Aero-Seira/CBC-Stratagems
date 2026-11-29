package com.aeroseira.cbcstratagems.stratagem;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import io.netty.buffer.Unpooled;
import java.util.List;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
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
