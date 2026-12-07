package com.aeroseira.cbcstratagems.stratagem;

import com.aeroseira.cbcstratagems.CBCStratagems;
import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import io.netty.buffer.Unpooled;
import java.util.List;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.network.connection.ConnectionType;

@GameTestHolder("minecraft")
@PrefixGameTestTemplate(false)
public class VectorPathGameTests {
    private static final String EMPTY = "bastion/mobs/empty";
    private static final Vec3 MARKER = new Vec3(12.5, 70, -33.5);
    private static final Vec3 START = new Vec3(2, 0, -4);
    private static final Vec3 END = new Vec3(8, 0, 4); // Ten blocks along a diagonal.

    @GameTest(template = EMPTY)
    public static void legacyPathSpacing(GameTestHelper test) {
        var entry = definition(pathJson()).firePlan().volleys().getFirst();
        test.assertTrue(entry.targeting().pathSpeed() == 0, "omitted speed selects Auto");
        Vec3 middle = new Vec3(5, 0, 0);
        assertTargets(test, entry.withTiming(40, 3, 0, 2, 30), START, middle, END, START, middle, END);
        assertTargets(test, entry.withTiming(40, 1, 0, 2, 30), START, START);
        test.succeed();
    }

    @GameTest(template = EMPTY)
    public static void timedPathAcrossRounds(GameTestHelper test) {
        var path = pathJson();
        path.addProperty("path_speed", 5.0);
        var entry = definition(path).firePlan().volleys().getFirst();
        Vec3 quarter = new Vec3(3.5, 0, -2);
        Vec3 half = new Vec3(5, 0, 0);
        Vec3 threeQuarters = new Vec3(6.5, 0, 2);
        assertTargets(test, entry.withTiming(40, 3, 10, 1, 0), START, quarter, half);
        assertTargets(test, entry.withTiming(40, 3, 10, 2, 30), START, quarter, half, threeQuarters, END, END);
        // Overlapping rounds can fire at the same tick with different per-round shot indices.
        assertTargets(test, entry.withTiming(40, 2, 10, 2, 10), START, quarter, quarter, half);

        path.addProperty("relative_to_thrower", true);
        var rotated = definition(path).firePlan().volleys().getFirst();
        assertTargets(test, rotated.withTiming(40, 1, 0, 3, 30),
                new Vec3(-4, 0, -2), new Vec3(2, 0, -6.5), new Vec3(4, 0, -8));

        path.addProperty("relative_to_thrower", false);
        path.addProperty("end_offset_x", START.x + 0.0000005);
        path.addProperty("end_offset_z", START.z);
        var tiny = definition(path).firePlan().volleys().getFirst();
        assertTargets(test, tiny.withTiming(40, 2, 20, 1, 0), START, START);
        test.succeed();
    }

    @GameTest(template = EMPTY)
    public static void pathSpeedCodecsAndBounds(GameTestHelper test) {
        var path = pathJson();
        for (double speed : new double[]{0, 12.56789, 512}) {
            path.addProperty("path_speed", speed);
            var definition = definition(path);
            test.assertTrue(StratagemValidator.validateDefinition(definition).isEmpty(), "valid speed " + speed);
            var spec = definition.firePlan().volleys().getFirst().targeting();
            test.assertTrue(spec.pathSpeed() == speed, "decoded and normalized speed " + speed);
            var json = StratagemTargetingSpec.CODEC.encodeStart(JsonOps.INSTANCE, spec).getOrThrow();
            test.assertTrue(spec.equals(StratagemTargetingSpec.CODEC.parse(JsonOps.INSTANCE, json).getOrThrow()), "JSON round trip");
            var buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), test.getLevel().registryAccess(), ConnectionType.NEOFORGE);
            try {
                StratagemTargetingSpec.STREAM_CODEC.encode(buf, spec);
                test.assertTrue(spec.equals(StratagemTargetingSpec.STREAM_CODEC.decode(buf)) && !buf.isReadable(), "stream round trip");
            } finally {
                buf.release();
            }
        }
        for (double invalid : new double[]{-0.01, 512.01, Double.NaN, Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY}) {
            path.addProperty("path_speed", invalid);
            var errors = StratagemValidator.validateDefinition(definition(path));
            test.assertTrue(errors.stream().anyMatch(error -> error.contains(".targeting.path_speed")), "reject " + invalid);
        }
        test.succeed();
    }

    private static JsonObject pathJson() {
        var path = new JsonObject();
        path.addProperty("type", "vector_path");
        path.addProperty("start_offset_x", START.x);
        path.addProperty("start_offset_z", START.z);
        path.addProperty("end_offset_x", END.x);
        path.addProperty("end_offset_z", END.z);
        return path;
    }

    private static StratagemDefinition definition(JsonObject path) {
        var id = CBCStratagems.id("orbital_precision_strike");
        var json = StratagemRegistry.get(id).orElseThrow().encode().getOrThrow().getAsJsonObject();
        json.getAsJsonObject("fire_plan").getAsJsonArray("volleys").get(0).getAsJsonObject().add("targeting", path);
        return StratagemDefinition.decode(id, json).getOrThrow();
    }

    private static void assertTargets(GameTestHelper test, StratagemFireEntry entry, Vec3... expectedOffsets) {
        var shots = StratagemFireSchedule.schedule(new StratagemFirePlan(List.of(entry)));
        test.assertTrue(shots.size() == expectedOffsets.length, "scheduled shot count");
        for (int i = 0; i < shots.size(); i++) {
            var shot = shots.get(i);
            Vec3 actual = entry.targeting().targetPosition(test.getLevel(), MARKER, shot, null, 90);
            Vec3 expected = MARKER.add(expectedOffsets[i]);
            test.assertTrue(actual.distanceTo(expected) < 1e-9, "tick " + shot.fireTick() + " expected " + expected + ", got " + actual);
        }
    }
}
