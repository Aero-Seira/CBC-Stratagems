package com.aeroseira.cbcstratagems.stratagem;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class WorldSoundCurveTest {
    @ParameterizedTest
    @CsvSource({
        "FIRE,.72,220,1.10,640", "INCOMING,.58,95,1.20,384", "IMPACT,.68,95,1.20,320",
        "HEAVY,.88,120,1.25,512", "SUPER_HEAVY,.94,145,1.20,512", "NUCLEAR,1,185,1.15,640",
        "FUSION_PLASMA,.50,140,1.20,448", "RAIL,.92,135,1.20,448", "AIRBURST,.85,115,1.25,384",
        "BOMBLET,.72,90,1.25,320", "STRAFE,.62,85,1.25,288"
    })
    void gainAndSmoothBoundary(WorldSoundCurve profile, double near, double knee, double exponent, int radius) {
        assertEquals(radius, profile.radius);
        for (double d : List.of(0., 30., 80., 100., 160., 200., 300., 350., .85 * radius, .925 * radius, (double) radius)) {
            double t = Math.clamp((d - .85 * radius) / (.15 * radius), 0, 1);
            double fade = (1 - t) * (1 - t) * (1 + 2 * t);
            assertEquals(near * fade / (1 + Math.pow(d / knee, exponent)), profile.gain(d), 1e-6);
        }
        for (int d = 1; d <= radius; d++) assertTrue(profile.gain(d) < profile.gain(d - 1));
        assertTrue(profile.gain(160) > .15 && profile.gain(250) > 0);
        assertTrue(profile.gain(radius - .01) < 1e-6);
        assertEquals(0, profile.gain(radius + 1));
    }

    @Test void acousticDelayAndNearFieldHierarchy() {
        for (int d = 0; d <= 30; d++) {
            assertTrue(WorldSoundCurve.HEAVY.gain(d) > WorldSoundCurve.FIRE.gain(d));
            assertTrue(WorldSoundCurve.HEAVY.gain(d) > WorldSoundCurve.IMPACT.gain(d));
            assertTrue(Math.min(WorldSoundCurve.FIRE.gain(d), WorldSoundCurve.IMPACT.gain(d)) > WorldSoundCurve.INCOMING.gain(d));
        }
        for (int d = 0; d <= 640; d++) {
            assertEquals(Math.min(2, d / 80), WorldSoundCurve.FIRE.delay(d));
            assertEquals(0, WorldSoundCurve.INCOMING.delay(d));
            assertEquals((int) (d / 17.15), WorldSoundCurve.IMPACT.delay(d));
            assertEquals(WorldSoundCurve.IMPACT.delay(d), WorldSoundCurve.HEAVY.delay(d));
        }
    }

    @Test void orbitalDefinitionsPreserveSeparationAtEveryAudibleLaunchDistance() throws Exception {
        for (String name : List.of("orbital_precision_strike", "orbital_gas_strike", "orbital_120mm_he_barrage",
                "orbital_airburst_strike", "orbital_railcannon_strike")) {
            String path = "/data/cbc_stratagems/cbc_stratagems/stratagems/" + name + ".json";
            try (var reader = new InputStreamReader(getClass().getResourceAsStream(path), StandardCharsets.UTF_8)) {
                var json = JsonParser.parseReader(reader).getAsJsonObject();
                var plan = StratagemFirePlan.CODEC.parse(JsonOps.INSTANCE, json.get("fire_plan")).getOrThrow();
                var spec = plan.volleys().getFirst().launch();
                assertTrue(spec.fireSound().isPresent() && spec.incomingSound().isPresent(), name);
                int start = -json.get("countdown_ticks").getAsInt() - 20;
                for (int travel = 1; travel <= 100; travel++) {
                    var ticks = StratagemFireSchedule.audioTicks(start, -travel, 0, spec);
                    assertTrue(ticks.fire() + WorldSoundCurve.FIRE.delay(640) <= ticks.incoming() - 4);
                }
            }
        }
    }

    @Test void airburstIncomingDefaultsTo32TicksBeforeImpact() {
        var cue = ResourceLocation.parse("cbc_stratagems:orbital_airburst_incoming");
        assertEquals(-32, StratagemLaunchSpec.DEFAULT.withIncomingSound(Optional.of(cue)).resolvedIncomingOffsetTicks());
    }

    @Test void shortCountdownAndPositiveCustomOffsets() {
        var id = Optional.of(ResourceLocation.parse("example:cue"));
        var custom = StratagemLaunchSpec.DEFAULT.withLaunchParameters(220, 0, 16, 0)
                .withFireSound(id).withIncomingSound(id).withSoundOffsets(0, Optional.of(-28));
        var shortEta = StratagemFireSchedule.audioTicks(0, 0, 4, custom);
        assertEquals(new StratagemFireSchedule.AudioTicks(0, 6), shortEta);
        assertEquals(2, WorldSoundCurve.FIRE.delay(Math.hypot(220, 180)));
        var positive = custom.withSoundOffsets(12, Optional.of(-28));
        assertEquals(new StratagemFireSchedule.AudioTicks(22, 0), StratagemFireSchedule.audioTicks(0, 10, 20, positive));
    }
}
