package com.aeroseira.cbcstratagems.entity;

import com.aeroseira.cbcstratagems.CBCStratagems;
import com.aeroseira.cbcstratagems.network.ClientboundStratagemUiSoundPacket;
import com.aeroseira.cbcstratagems.network.ClientboundStratagemWorldSoundPacket;
import com.aeroseira.cbcstratagems.stratagem.WorldSoundCurve;
import com.aeroseira.cbcstratagems.network.ClientboundPlayerStratagemDataPacket;
import com.aeroseira.cbcstratagems.network.ServerboundSaveCustomStratagemPacket;
import com.aeroseira.cbcstratagems.player.PlayerStratagemCooldown;
import com.aeroseira.cbcstratagems.player.PlayerStratagemDataManager;
import com.aeroseira.cbcstratagems.registry.ModAttachments;
import com.aeroseira.cbcstratagems.registry.ModConfigs;
import com.aeroseira.cbcstratagems.registry.ModCreativeTabs;
import com.aeroseira.cbcstratagems.registry.ModDataComponents;
import com.aeroseira.cbcstratagems.registry.ModEntityTypes;
import com.aeroseira.cbcstratagems.stratagem.StratagemDefinition;
import com.aeroseira.cbcstratagems.stratagem.StratagemFirePlan;
import com.aeroseira.cbcstratagems.stratagem.StratagemRegistry;
import com.aeroseira.cbcstratagems.stratagem.StratagemTargetingSpec;
import com.aeroseira.cbcstratagems.stratagem.StratagemTrajectorySpec;
import com.aeroseira.cbcstratagems.stratagem.StratagemValidator;
import com.google.gson.JsonObject;
import com.mojang.authlib.GameProfile;
import com.mojang.brigadier.suggestion.Suggestion;
import com.mojang.serialization.JsonOps;
import io.netty.buffer.Unpooled;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.network.connection.ConnectionType;

@GameTestHolder("minecraft")
@PrefixGameTestTemplate(false)
public class SprintOneGameTests {
    private static final String EMPTY = "bastion/mobs/empty";
    private static final ResourceLocation ID = CBCStratagems.id("debug_test");

    @GameTest(template = EMPTY)
    public static void builtInStratagemsLoad(GameTestHelper test) {
        var definitions = StratagemRegistry.definitions();
        for (String id : List.of("debug_test", "debug_120mm_he_barrage", "orbital_380mm_he_barrage",
                "eagle_500kg_bomb", "experimental_hellbomb", "shredder_nuke")) {
            test.assertTrue(StratagemRegistry.contains(CBCStratagems.id(id)), "Missing built-in stratagem " + id);
        }
        var fireSounds = Map.of("orbital_380mm_he_barrage", "orbital_fire", "orbital_airburst_strike", "orbital_fire",
                "orbital_railcannon_strike", "railcannon_fire", "eagle_500kg_bomb", "eagle_flyby",
                "eagle_cluster_bomb", "eagle_flyby", "eagle_strafing_run", "eagle_flyby");
        fireSounds.forEach((id, sound) -> {
            var plan = StratagemRegistry.get(CBCStratagems.id(id)).orElseThrow().firePlan();
            for (var volley : plan.volleys()) {
                test.assertTrue(volley.launch().fireSound().orElseThrow().equals(CBCStratagems.id(sound)), id);
            }
        });
        var eagle = StratagemRegistry.get(CBCStratagems.id("eagle_cluster_bomb")).orElseThrow().firePlan().volleys().getFirst();
        test.assertTrue(eagle.shots() == 3 && eagle.targeting().relativeToThrower()
                && eagle.targeting().vectorPathOffset(0, 3, 0).equals(new Vec3(-12, 0, 0))
                && eagle.targeting().vectorPathOffset(2, 3, 8).equals(new Vec3(12, 0, 0)), "lateral Eagle pass");
        var strafe = StratagemRegistry.get(CBCStratagems.id("eagle_strafing_run")).orElseThrow().firePlan().volleys().getFirst();
        test.assertTrue(strafe.projectileStack().id().equals(CBCStratagems.id("strafe_autocannon_round"))
                && strafe.shots() == 30 && strafe.shotIntervalTicks() == .5
                && strafe.projectileStack().fuze().isEmpty() && strafe.projectileStack().tracer().isPresent(), "contact strafe volley");
        var airburst = StratagemRegistry.get(CBCStratagems.id("orbital_airburst_strike")).orElseThrow().firePlan().volleys().getFirst();
        test.assertTrue(airburst.repeat() == 4 && airburst.repeatIntervalTicks() == 70
                && airburst.trajectory().spawnDistance() == 42, "four angled orbital salvos");
        var conflicts = StratagemValidator.validateNoPrefixConflicts(definitions);
        test.assertTrue(conflicts.isEmpty(), "Conflicting stratagem commands: " + conflicts);
        test.succeed();
    }

    @GameTest(template = EMPTY)
    public static void eightHeadings(GameTestHelper test) {
        var path = StratagemTargetingSpec.CODEC.parse(JsonOps.INSTANCE, targeting(true)).getOrThrow();
        var ahead = StratagemTrajectorySpec.CODEC.parse(JsonOps.INSTANCE, trajectory(true, 0)).getOrThrow();
        var side = StratagemTrajectorySpec.CODEC.parse(JsonOps.INSTANCE, trajectory(true, 90)).getOrThrow();
        // Expected compass headings in Minecraft yaw order: S, SW, W, NW, N, NE, E, SE.
        int[][] headings = {{0, 1}, {-1, 1}, {-1, 0}, {-1, -1}, {0, -1}, {1, -1}, {1, 0}, {1, 1}};
        Vec3 marker = new Vec3(12, 80, -35);
        for (int i = 0; i < headings.length; i++) {
            float yaw = i * 45 - 360;
            Vec3 forward = new Vec3(headings[i][0], 0, headings[i][1]).normalize();
            Vec3 right = new Vec3(-forward.z, 0, forward.x);
            Vec3 start = path.targetPosition(test.getLevel(), marker, 0, 3, null, yaw);
            Vec3 end = path.targetPosition(test.getLevel(), marker, 2, 3, null, yaw);
            near(test, start, marker.add(forward), "path forward at " + yaw);
            near(test, end, marker.add(right), "path right at " + yaw);
            near(test, path.targetPosition(test.getLevel(), marker, 1, 3, null, yaw), start.lerp(end, 0.5), "path midpoint");
            near(test, ahead.fixedSpawnOffset(yaw), forward, "fixed forward at " + yaw);
            near(test, side.fixedSpawnOffset(yaw), right, "fixed right at " + yaw);
        }
        test.succeed();
    }

    @GameTest(template = EMPTY)
    public static void oldJsonAndPacketRoundTrips(GameTestHelper test) {
        var old = definition(false, false);
        var entry = old.firePlan().volleys().getFirst();
        test.assertTrue(!entry.targeting().relativeToThrower() && !entry.trajectory().relativeToThrower(), "omitted flags default to false");
        near(test, entry.targeting().targetPosition(test.getLevel(), Vec3.ZERO, 0, 2, null, 45), new Vec3(0, 0, -1), "absolute targeting");
        near(test, entry.trajectory().fixedSpawnOffset(45), new Vec3(1, 0, 0), "absolute bearing");
        for (var def : List.of(old, definition(true, false), definition(false, true), definition(true, true))) {
            test.assertTrue(StratagemValidator.validateDefinition(def).isEmpty(), "definition validates");
            var saved = new ServerboundSaveCustomStratagemPacket(def.summary(), false, true);
            roundTrip(test, ServerboundSaveCustomStratagemPacket.STREAM_CODEC, saved);
            var json = def.encode().getOrThrow();
            test.assertTrue(def.equals(StratagemDefinition.decode(ID, json).getOrThrow()), "definition JSON round trip");
        }
        roundTrip(test, ClientboundStratagemUiSoundPacket.CODEC, new ClientboundStratagemUiSoundPacket(ID, .8f));
        for (var profile : WorldSoundCurve.values())
            roundTrip(test, ClientboundStratagemWorldSoundPacket.CODEC,
                    new ClientboundStratagemWorldSoundPacket(ID, new Vec3(180.5, 220.25, -38.5), profile, 1.03f));
        roundTrip(test, ClientboundPlayerStratagemDataPacket.STREAM_CODEC,
                new ClientboundPlayerStratagemDataPacket(List.of(ID), List.of(new PlayerStratagemCooldown(ID, 800)), true));
        test.succeed();
    }

    @GameTest(template = EMPTY)
    public static void beaconLandingAndMarkerReload(GameTestHelper test) {
        var level = test.getLevel();
        var player = new FakePlayer(level, new GameProfile(UUID.randomUUID(), "Thrower"));
        float yaw = -137.125F;
        player.setYRot(yaw);
        var beacon = new StratagemBeaconProjectile(level, player, ID);
        player.setYRot(23);
        CompoundTag saved = beacon.saveWithoutId(new CompoundTag());
        test.assertTrue(saved.getFloat("thrower_yaw") == yaw, "beacon retained release yaw");
        var restored = new StratagemBeaconProjectile(ModEntityTypes.STRATAGEM_BEACON.get(), level);
        restored.load(saved);
        restored.setOwner(player); // The fake player has no network connection or world tracker entry.
        BlockPos pos = test.absolutePos(BlockPos.ZERO).above(3);
        Vec3 hit = Vec3.atCenterOf(pos);
        restored.setDeltaMovement(1, .2, .1);
        restored.onHit(new BlockHitResult(hit, Direction.WEST, pos, false));
        test.assertTrue(!restored.isRemoved() && restored.getDeltaMovement().x < 0
                && restored.getDeltaMovement().length() < 1, "wall reflects and damps the orb");
        test.assertTrue(restored.saveWithoutId(new CompoundTag()).contains("first_bounce"), "retry time survives save");
        restored.onHit(new BlockHitResult(hit, Direction.UP, pos, false));
        var markers = level.getEntitiesOfClass(StratagemMarkerEntity.class, new AABB(pos).inflate(1));
        test.assertTrue(markers.size() == 1, "restored beacon created one marker");
        var marker = markers.getFirst();
        CompoundTag landed = marker.saveWithoutId(new CompoundTag());
        test.assertTrue(landed.getFloat("thrower_yaw") == yaw && landed.contains("fire_plan_snapshot"), "landing transferred yaw and snapshot");
        // Restore a mid-strike save with relative volleys even though the registry definition is absolute.
        var snapshot = definition(true, true).firePlan();
        landed.put("fire_plan_snapshot", StratagemFirePlan.CODEC.encodeStart(NbtOps.INSTANCE, snapshot).getOrThrow());
        landed.putBoolean("strike_started", true);
        landed.putInt("next_scheduled_shot_index", 1);
        var resumed = new StratagemMarkerEntity(ModEntityTypes.STRATAGEM_MARKER.get(), level);
        resumed.load(landed);
        CompoundTag again = resumed.saveWithoutId(new CompoundTag());
        test.assertTrue(again.getFloat("thrower_yaw") == yaw && again.getInt("next_scheduled_shot_index") == 1
                && landed.get("fire_plan_snapshot").equals(again.get("fire_plan_snapshot")), "marker reload retained orientation, plan and cursor");
        marker.discard();
        test.succeed();
    }

    @GameTest(template = EMPTY)
    public static void operatorCommandsAndCooldowns(GameTestHelper test) throws Exception {
        var level = test.getLevel();
        var player = new FakePlayer(level, new GameProfile(UUID.randomUUID(), "Operator"));
        var source = level.getServer().createCommandSourceStack().withEntity(player).withPermission(2).withSuppressedOutput();
        var dispatcher = level.getServer().getCommands().getDispatcher();
        var data = player.getData(ModAttachments.PLAYER_STRATAGEM_DATA);
        boolean previousDebug = ModConfigs.NO_COOLDOWN.get();
        double previousMultiplier = ModConfigs.COOLDOWN_MULTIPLIER.get();
        try {
            var root = dispatcher.getRoot().getChild("cbcstratagems");
            test.assertTrue(!root.canUse(source.withPermission(1)) && root.canUse(source), "operator permission gate");
            var suggestions = dispatcher.getCompletionSuggestions(dispatcher.parse("cbcstratagems unlock @s ", source))
                    .join().getList().stream().map(Suggestion::getText).toList();
            test.assertTrue(suggestions.contains("all") && suggestions.contains(ID.toString()), "ID and all suggestions");
            var booleans = dispatcher.getCompletionSuggestions(dispatcher.parse("cbcstratagems debug nocooldown ", source))
                    .join().getList().stream().map(Suggestion::getText).toList();
            test.assertTrue(booleans.containsAll(List.of("true", "false")), "debug boolean suggestions");
            test.assertTrue(dispatcher.execute("cbcstratagems unlock @s missing:unknown", source) == 0, "unknown ID");
            test.assertTrue(dispatcher.execute("cbcstratagems unlock @s " + ID, source) == 1 && data.isUnlocked(ID), "single unlock");
            test.assertTrue(dispatcher.execute("cbcstratagems unlock @s " + ID, source) == 0, "duplicate unlock");
            dispatcher.execute("cbcstratagems unlock @s all", source);
            test.assertTrue(StratagemRegistry.definitions().stream().allMatch(d -> data.isUnlocked(d.id())), "all unlocks");

            dispatcher.execute("cbcstratagems debug nocooldown false", source);
            long now = level.getGameTime();
            for (double multiplier : new double[]{0, 0.5, 1, 10}) {
                ModConfigs.COOLDOWN_MULTIPLIER.set(multiplier);
                PlayerStratagemDataManager.applyCooldown(player, ID, 7);
                long expected = multiplier == 0 ? 0 : now + Math.round(7 * multiplier);
                test.assertTrue(PlayerStratagemDataManager.getCooldownEnd(player, ID) == expected, "scaled duration at " + multiplier);
            }
            long original = data.getCooldownEnd(ID);
            dispatcher.execute("cbcstratagems debug nocooldown true", source);
            test.assertTrue(PlayerStratagemDataManager.getCooldownEnd(player, ID) == 0, "existing cooldown is ready");
            PlayerStratagemDataManager.applyCooldown(player, ID, 45);
            test.assertTrue(data.getCooldownEnd(ID) == original, "debug skipped cooldown write");
            dispatcher.execute("cbcstratagems debug nocooldown false", source);
            test.assertTrue(PlayerStratagemDataManager.getCooldownEnd(player, ID) == original, "remaining deadline restored");
            test.assertTrue(dispatcher.execute("cbcstratagems resetcooldown @s", source) == 1
                    && data.cooldowns().isEmpty() && data.isUnlocked(ID), "reset kept unlocks");
        } finally {
            ModConfigs.NO_COOLDOWN.set(previousDebug);
            ModConfigs.COOLDOWN_MULTIPLIER.set(previousMultiplier);
            ModConfigs.SERVER_SPEC.save();
        }
        test.succeed();
    }

    @GameTest(template = EMPTY)
    public static void boundCreativeLicenses(GameTestHelper test) {
        var level = test.getLevel();
        var tab = ModCreativeTabs.CBC_STRATAGEMS.get();
        tab.buildContents(new CreativeModeTab.ItemDisplayParameters(level.enabledFeatures(), true, level.registryAccess()));
        var boundIds = tab.getDisplayItems().stream().map(stack -> stack.get(ModDataComponents.LICENSE_STRATAGEM))
                .filter(Objects::nonNull).toList();
        var expected = StratagemRegistry.definitions().stream().map(StratagemDefinition::id).sorted(ResourceLocation::compareNamespaced).toList();
        test.assertTrue(expected.contains(ID) && expected.equals(boundIds), "one bound license per active ID in namespace/path order");
        test.succeed();
    }

    private static StratagemDefinition definition(boolean relativeTargeting, boolean relativeTrajectory) {
        var json = StratagemRegistry.get(ID).orElseThrow().encode().getOrThrow().getAsJsonObject();
        var volley = json.getAsJsonObject("fire_plan").getAsJsonArray("volleys").get(0).getAsJsonObject();
        volley.add("targeting", targeting(relativeTargeting));
        volley.add("trajectory", trajectory(relativeTrajectory, 90));
        return StratagemDefinition.decode(ID, json).getOrThrow();
    }

    private static JsonObject targeting(boolean relative) {
        JsonObject json = new JsonObject();
        json.addProperty("type", "vector_path");
        json.addProperty("start_offset_z", -1);
        json.addProperty("end_offset_x", 1);
        if (relative) json.addProperty("relative_to_thrower", true);
        return json;
    }

    private static JsonObject trajectory(boolean relative, int bearing) {
        JsonObject json = new JsonObject();
        json.addProperty("mode", "fixed");
        json.addProperty("spawn_bearing_degrees", bearing);
        json.addProperty("spawn_distance", 1);
        if (relative) json.addProperty("relative_to_thrower", true);
        return json;
    }

    private static <T> void roundTrip(GameTestHelper test, StreamCodec<RegistryFriendlyByteBuf, T> codec, T value) {
        var buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), test.getLevel().registryAccess(), ConnectionType.NEOFORGE);
        try {
            codec.encode(buf, value);
            test.assertTrue(value.equals(codec.decode(buf)) && !buf.isReadable(), "packet round trip " + value.getClass().getSimpleName());
        } finally {
            buf.release();
        }
    }

    private static void near(GameTestHelper test, Vec3 actual, Vec3 expected, String message) {
        test.assertTrue(actual.distanceTo(expected) < 1e-9, message + " expected " + expected + ", got " + actual);
    }
}
