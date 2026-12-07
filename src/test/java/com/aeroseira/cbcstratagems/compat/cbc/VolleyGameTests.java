package com.aeroseira.cbcstratagems.compat.cbc;

import com.aeroseira.cbcstratagems.CBCStratagems;
import com.aeroseira.cbcstratagems.entity.StratagemMarkerEntity;
import com.aeroseira.cbcstratagems.registry.ModEntityTypes;
import com.aeroseira.cbcstratagems.stratagem.StratagemCommand;
import com.aeroseira.cbcstratagems.stratagem.StratagemRegistry;
import com.aeroseira.cbcstratagems.stratagem.ProjectileAudio;
import com.aeroseira.cbcstratagems.stratagem.StratagemEnvironment;
import com.aeroseira.cbcstratagems.stratagem.StratagemTrajectoryMode;
import com.aeroseira.cbcstratagems.stratagem.StratagemDefinition;
import com.aeroseira.cbcstratagems.stratagem.StratagemFireEntry;
import com.aeroseira.cbcstratagems.stratagem.StratagemFirePlan;
import com.aeroseira.cbcstratagems.stratagem.StratagemImpactEffect;
import com.aeroseira.cbcstratagems.stratagem.StratagemLaunchSpec;
import com.aeroseira.cbcstratagems.stratagem.StratagemMotionMode;
import com.aeroseira.cbcstratagems.stratagem.StratagemOriginLock;
import com.aeroseira.cbcstratagems.stratagem.StratagemProjectileStackSpec;
import com.aeroseira.cbcstratagems.stratagem.StratagemTargetingSpec;
import com.aeroseira.cbcstratagems.stratagem.StratagemTrajectorySpec;
import com.aeroseira.cbcstratagems.stratagem.StratagemValidator;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import io.netty.buffer.Unpooled;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import com.aeroseira.cbcstratagems.AudioObserver;
import com.aeroseira.cbcstratagems.network.ClientboundStratagemWorldSoundPacket;
import com.aeroseira.cbcstratagems.stratagem.WorldSoundCurve;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.network.connection.ConnectionType;
import rbasamoyai.createbigcannons.config.CBCConfigs;
import rbasamoyai.createbigcannons.munitions.AbstractCannonProjectile;
import rbasamoyai.createbigcannons.network.ClientboundPlayBlockHitEffectPacket;

@GameTestHolder("minecraft")
@PrefixGameTestTemplate(false)
public final class VolleyGameTests {
    private static final String EMPTY = "bastion/mobs/empty";
    private static final ResourceLocation TIP = ResourceLocation.parse("createbigcannons:tracer_tip");
    private static final StratagemLaunchSpec GLIDE = new StratagemLaunchSpec(16, 0, 2, 0,
            StratagemMotionMode.GLIDE, false, true, StratagemImpactEffect.SPARKS);

    private static StratagemProjectileStackSpec ammo(String name) {
        return new StratagemProjectileStackSpec(ResourceLocation.fromNamespaceAndPath("createbigcannons", name),
                1, Optional.empty(), Optional.empty(), Optional.empty());
    }

    private static StratagemDefinition definition(StratagemFireEntry volley) {
        var id = CBCStratagems.id("orbital_precision_strike");
        return new StratagemDefinition(id, Component.literal("Test"), id, List.of(StratagemCommand.UP),
                0, 0, new StratagemFirePlan(List.of(volley)));
    }

    @GameTest(template = EMPTY, batch = "trajectory_boundary")
    public static void trajectoryChunkBoundary(GameTestHelper test) {
        var level = test.getLevel();
        var source = level.getChunkSource();
        var anchor = test.absolutePos(BlockPos.ZERO);
        int cx = anchor.getX() >> 4, cz = anchor.getZ() >> 4;
        while (source.getChunkNow(cx, cz - 1) != null) cz--;
        var target = new Vec3(cx * 16 + 8.5, level.getMaxBuildHeight() - 40, cz * 16 + 1.5);

        var fixed = boundaryVolley(StratagemTrajectoryMode.FIXED, 1, 6);
        var plan = definition(fixed).firePlan();
        var result = StratagemEnvironment.validateObstructions(level, target, plan, 0);
        test.assertTrue(!result.clear() && !result.terrainLoaded(), "fixed path crosses missing northern chunk");
        test.assertTrue(source.getChunkNow(cx, cz - 1) == null, "preflight kept neighbor absent");

        var auto = boundaryVolley(StratagemTrajectoryMode.AUTO, 2, 6);
        var path = StratagemEnvironment.resolveFirePath(level, target, auto, 0);
        test.assertTrue(path.terrainLoaded() && path.horizontalOffset().z > 5, "auto selects loaded southern path");
        int south = cz + 1;
        while (source.getChunkNow(cx, south) != null) south++;
        double radius = (south - cz + 1) * 16.0;
        var bothMissing = definition(boundaryVolley(StratagemTrajectoryMode.AUTO, 2, radius)).firePlan();
        result = StratagemEnvironment.validateObstructions(level, target, bothMissing, 0);
        test.assertTrue(!result.clear() && !result.terrainLoaded(), "no loaded auto candidate");
        test.assertTrue(source.getChunkNow(cx, cz - 1) == null && source.getChunkNow(cx, south) == null,
                "auto kept both neighbors absent");

        var vertical = definition(boundaryVolley(StratagemTrajectoryMode.FIXED, 1, 0)).firePlan();
        var wall = BlockPos.containing(target).above(3);
        var previous = level.getBlockState(wall);
        level.setBlock(wall, Blocks.STONE.defaultBlockState(), 18);
        result = StratagemEnvironment.validateObstructions(level, target, vertical, 0);
        test.assertTrue(!result.clear() && result.terrainLoaded() && result.obstructionBlocks() == 1,
                "known wall rejected by obstruction limit");
        level.setBlock(wall, previous, 18);

        for (boolean prechecked : List.of(false, true)) {
            var marker = new StratagemMarkerEntity(ModEntityTypes.STRATAGEM_MARKER.get(), level);
            marker.configure(definition(fixed).id(), null, target, 0);
            var saved = marker.saveWithoutId(new CompoundTag());
            saved.putInt("total_countdown_ticks", 0);
            saved.putBoolean("environment_checked", prechecked);
            saved.put("fire_plan_snapshot", StratagemFirePlan.CODEC.encodeStart(NbtOps.INSTANCE, plan).getOrThrow());
            marker.load(saved);
            marker.tick();
            test.assertTrue(marker.isRemoved() != prechecked && marker.saveWithoutId(new CompoundTag()).getBoolean("strike_started") == prechecked,
                    "preflight denies the strike and a prechecked marker maintains the impact timeline");
            var spawn = target.add(0, GLIDE.spawnHeight(), -6);
            test.assertTrue(level.getEntitiesOfClass(AbstractCannonProjectile.class, AABB.ofSize(spawn, 2, 2, 2)).isEmpty(),
                    "no projectile spawned across the boundary");
            test.assertTrue(source.getChunkNow(cx, cz - 1) == null, "marker kept neighbor absent");
        }
        test.succeed();
    }

    @GameTest(template = EMPTY, batch = "impact_eta")
    public static void impactEtaAndLaunchAudio(GameTestHelper test) {
        var incoming = ResourceLocation.parse("test:immediate_incoming");
        var fire = CBCStratagems.id("orbital_fire");
        var contact = CBCStratagems.id("eagle_500kg_impact");
        var launch = GLIDE.withLaunchParameters(14, 0, 2, 0)
                .withSoundOffsets(-4, Optional.of(-35)).withImpactSound(Optional.of(contact)).withIncomingSound(Optional.of(incoming)).withFireSound(Optional.of(fire));
        var entry = new StratagemFireEntry(ammo("ap_shot"), 0, 1, 0, 1, 0, StratagemTargetingSpec.DEFAULT,
                boundaryVolley(StratagemTrajectoryMode.FIXED, 1, 0).trajectory(), launch);
        var level = test.getLevel();
        var surface = test.absolutePos(BlockPos.ZERO).above(30);
        Vec3 target = Vec3.atBottomCenterOf(surface).add(0, .95, 0);
        var previous = level.getBlockState(surface);
        level.setBlockAndUpdate(surface, Blocks.BEDROCK.defaultBlockState());
        for (int configured : List.of(40, 0)) {
            var marker = new StratagemMarkerEntity(ModEntityTypes.STRATAGEM_MARKER.get(), level);
            marker.configure(definition(entry).id(), null, target, 0);
            var saved = marker.saveWithoutId(new CompoundTag());
            saved.putInt("total_countdown_ticks", configured);
            saved.put("fire_plan_snapshot", StratagemFirePlan.CODEC.encodeStart(NbtOps.INSTANCE, definition(entry).firePlan()).getOrThrow());
            marker.load(saved);
            var voices = new ArrayList<ResourceLocation>();
            var shots = new ArrayList<AbstractCannonProjectile>();
            Consumer<ClientboundStratagemWorldSoundPacket> sound = event -> {
                var id = event.sound();
                if (id.equals(fire)) {
                    test.assertTrue(event.profile() == WorldSoundCurve.FIRE && event.profile().radius == 640,
                            "orbital fire uses its fixed 640-block range");
                }
                if (id.equals(incoming)) {
                    test.assertTrue(event.profile() == WorldSoundCurve.INCOMING && event.profile().radius == 384,
                            "custom incoming sound reaches 384 blocks");
                }
                if (id.equals(fire) || id.equals(incoming) || id.equals(contact)) voices.add(id);
            };
            Consumer<EntityJoinLevelEvent> join = event -> {
                if (event.getEntity() instanceof AbstractCannonProjectile shell) shots.add(shell);
            };
            NeoForge.EVENT_BUS.addListener(EntityJoinLevelEvent.class, join);
            var observer = new AudioObserver(level, target, sound);
            int countdown = Math.max(configured, 7);
            int eta = countdown + (configured == 0 ? 0 : 20);
            try {
                for (int t = 0; t <= eta; t++) {
                    voices.clear();
                    if (!shots.isEmpty()) shots.getFirst().tick();
                    if (t == eta - 3) {
                        var restored = new StratagemMarkerEntity(ModEntityTypes.STRATAGEM_MARKER.get(), level);
                        restored.load(marker.saveWithoutId(new CompoundTag()));
                        marker = restored;
                    }
                    marker.tick();
                    test.assertTrue(marker.remainingTicks() == Math.max(0, countdown - t), "HUD ETA at " + t);
                    int arrival = t >= countdown && t < eta ? t - countdown + 1 : 0;
                    test.assertTrue(marker.arrivalTicks() == arrival, "arrival phase at " + t);
                    test.assertTrue(voices.contains(incoming) == (t == Math.max(6, eta - 35)), "incoming at " + t);
                    test.assertTrue(voices.contains(fire) == (t == Math.max(0, eta - 41)), "fire at " + t);
                    test.assertTrue(voices.contains(contact) == (t == eta), "bedrock contact at " + t);
                    test.assertTrue(shots.size() == (t >= eta - 7 ? 1 : 0), "launch count at " + t);
                    test.assertTrue(marker.isRemoved() == (t == eta), "beam deadline at " + t);
                }
            } finally {
                observer.close();
                NeoForge.EVENT_BUS.unregister(join);
                shots.forEach(Entity::discard);
            }
        }
        level.setBlockAndUpdate(surface, previous);
        checkShortCountdown(test);
        test.succeed();
    }

    @GameTest(template = EMPTY, batch = "he_audio")
    public static void nativeHeImpactCue(GameTestHelper test) {
        var level = test.getLevel();
        var entry = StratagemRegistry.get(CBCStratagems.id("orbital_120mm_he_barrage")).orElseThrow()
                .firePlan().volleys().getFirst();
        var surface = test.absolutePos(BlockPos.ZERO).above(40);
        var previous = level.getBlockState(surface);
        var target = Vec3.atCenterOf(surface);
        var origin = target.add(0, 16, 0);
        var detonationChance = CBCConfigs.server().munitions.impactFuzeDetonationChance;
        var previousChance = detonationChance.get();
        var heard = new ArrayList<ClientboundStratagemWorldSoundPacket>();
        try (var observer = new AudioObserver(level, target, heard::add)) {
            detonationChance.set(1.0);
            level.setBlockAndUpdate(surface, Blocks.BEDROCK.defaultBlockState());
            var tuned = entry.projectileStack();
            var nativeHe = new StratagemProjectileStackSpec(ResourceLocation.parse("createbigcannons:he_shell"),
                    tuned.count(), tuned.fuze(), tuned.tracer(), tuned.fluid());
            var result = CbcProjectileLauncher.launch(level, nativeHe, origin, target,
                    entry.launch(), null);
            test.assertTrue(result == CbcProjectileLaunchResult.SUCCESS, "120 mm HE shell launched");
            var shell = level.getEntitiesOfClass(AbstractCannonProjectile.class, AABB.ofSize(origin, 1, 1, 1)).getFirst();
            try {
                for (int i = 0; i < 12 && !shell.isRemoved(); i++) shell.tick();
                test.assertTrue(heard.size() == 1 && heard.getFirst().sound().equals(CBCStratagems.id("impact_120mm"))
                        && heard.getFirst().profile() == WorldSoundCurve.HEAVY, "one 512-block HE fuze cue: " + heard);
            } finally {
                shell.discard();
            }
        } finally {
            detonationChance.set(previousChance);
            level.setBlockAndUpdate(surface, previous);
        }
        test.succeed();
    }

    @GameTest(template = EMPTY, batch = "orbital_audio", skyAccess = true)
    public static void orbitalCueArrivalOrder(GameTestHelper test) {
        var level = test.getLevel();
        var target = test.absolutePos(BlockPos.ZERO).atY(72).getCenter();
        // Load the random-area scatter and all candidate sky origins, even at the edge of a test batch.
        var chunk = new net.minecraft.world.level.ChunkPos(BlockPos.containing(target));
        for (int dx = -6; dx <= 6; dx++) {
            for (int dz = -6; dz <= 6; dz++) level.getChunk(chunk.x + dx, chunk.z + dz);
        }
        for (String name : List.of("orbital_120mm_he_barrage", "orbital_airburst_strike",
                "orbital_railcannon_strike", "high_altitude")) {
            boolean custom = name.equals("high_altitude");
            var id = CBCStratagems.id(custom ? "orbital_airburst_strike" : name);
            var marker = new StratagemMarkerEntity(ModEntityTypes.STRATAGEM_MARKER.get(), level);
            marker.configure(id, null, target, 0);
            if (custom) {
                var base = boundaryVolley(StratagemTrajectoryMode.FIXED, 1, 180);
                var spec = GLIDE.withLaunchParameters(220, 0, 16, 0)
                        .withFireSound(Optional.of(CBCStratagems.id("orbital_fire")))
                        .withIncomingSound(Optional.of(CBCStratagems.id("orbital_incoming")))
                        .withSoundOffsets(0, Optional.of(-28));
                var entry = new StratagemFireEntry(base.projectileStack(), 0, 1, 0, 1, 0, base.targeting(), base.trajectory(), spec);
                var state = marker.saveWithoutId(new CompoundTag());
                state.put("fire_plan_snapshot", StratagemFirePlan.CODEC.encodeStart(NbtOps.INSTANCE,
                        new StratagemFirePlan(List.of(entry))).getOrThrow());
                marker.load(state);
                for (int z = 0; z <= 192; z += 16)
                    level.getChunk(BlockPos.containing(target.add(0, 0, -z)));
            }
            var heard = new ArrayList<ClientboundStratagemWorldSoundPacket>();
            var shots = new ArrayList<AbstractCannonProjectile>();
            Consumer<EntityJoinLevelEvent> join = event -> {
                if (event.getEntity() instanceof AbstractCannonProjectile shot) shots.add(shot);
            };
            NeoForge.EVENT_BUS.addListener(EntityJoinLevelEvent.class, join);
            int fire = -1, incoming = -1;
            Vec3 origin = null;
            try (var observer = new AudioObserver(level, target, heard::add)) {
                for (int elapsed = 0; elapsed <= marker.totalCountdownTicks() + 20 && (shots.isEmpty() || incoming < 0); elapsed++) {
                    marker.tick();
                    for (var cue : heard) {
                        String fireSound = name.equals("orbital_railcannon_strike") ? "railcannon_fire" : "orbital_fire";
                        var expected = cue.profile() == WorldSoundCurve.FIRE ? fireSound : "orbital_incoming";
                        test.assertTrue(cue.sound().equals(CBCStratagems.id(expected)), name + " cue " + expected);
                        if (cue.profile() == WorldSoundCurve.FIRE && fire < 0) {
                            fire = elapsed;
                            origin = cue.pos();
                        }
                        if (cue.profile() == WorldSoundCurve.INCOMING && incoming < 0) incoming = elapsed;
                    }
                    heard.clear();
                }
                test.assertTrue(fire >= 0 && incoming >= 0 && !shots.isEmpty(), name + " fire=" + fire + " incoming=" + incoming + " launched=" + shots.size());
                test.assertTrue(origin.equals(shots.getFirst().position()), name + " early fire uses actual origin");
                if (name.equals("orbital_airburst_strike")) {
                    test.assertTrue(ProjectileAudio.explosion(shots.getFirst()).equals(Optional.of(CBCStratagems.id("impact_airburst"))),
                            "airburst shell carries the selected main detonation");
                }
                if (custom) test.assertTrue(Math.abs(origin.distanceTo(target) - Math.hypot(220, 180)) < .01, "custom distance");
                for (int d = 0; d <= 640; d++)
                    test.assertTrue(incoming - (fire + WorldSoundCurve.FIRE.delay(d)) >= 4, name + " causal lead at " + d);
                CBCStratagems.LOGGER.info("Audio timing {} fire={} latestArrival={} incoming={}", name, fire, fire + 2, incoming);
            } finally {
                marker.discard();
                shots.forEach(Entity::discard);
                NeoForge.EVENT_BUS.unregister(join);
            }
        }
        test.succeed();
    }

    @GameTest(template = EMPTY, batch = "impact_order")
    public static void laterImpactCanLaunchFirst(GameTestHelper test) {
        var level = test.getLevel();
        var target = Vec3.atCenterOf(test.absolutePos(BlockPos.ZERO).above(25));
        var base = boundaryVolley(StratagemTrajectoryMode.FIXED, 1, 0);
        var slow = new StratagemFireEntry(base.projectileStack(), 3, 1, 0, 1, 0, base.targeting(),
                base.trajectory(), GLIDE.withLaunchParameters(24, 0, 2, 0));
        var fast = new StratagemFireEntry(base.projectileStack(), 0, 1, 0, 1, 0, base.targeting(),
                base.trajectory(), GLIDE.withLaunchParameters(6, 0, 2, 0));
        var plan = new StratagemFirePlan(List.of(fast, slow));
        var marker = new StratagemMarkerEntity(ModEntityTypes.STRATAGEM_MARKER.get(), level);
        marker.configure(definition(base).id(), null, target, 0);
        var saved = marker.saveWithoutId(new CompoundTag());
        saved.putInt("total_countdown_ticks", 0);
        saved.put("fire_plan_snapshot", StratagemFirePlan.CODEC.encodeStart(NbtOps.INSTANCE, plan).getOrThrow());
        marker.load(saved);
        var heights = new ArrayList<Double>();
        Consumer<EntityJoinLevelEvent> join = event -> {
            if (event.getEntity() instanceof AbstractCannonProjectile shell) heights.add(shell.getY() - target.y);
        };
        NeoForge.EVENT_BUS.addListener(EntityJoinLevelEvent.class, join);
        try {
            for (int elapsed = 0; elapsed <= 12; elapsed++) {
                if (elapsed == 1) {
                    var restored = new StratagemMarkerEntity(ModEntityTypes.STRATAGEM_MARKER.get(), level);
                    restored.load(marker.saveWithoutId(new CompoundTag()));
                    marker = restored;
                }
                marker.tick();
                test.assertTrue(heights.equals(elapsed < 6 ? List.of(24.0) : List.of(24.0, 6.0)), "launch order at " + elapsed);
                test.assertTrue(marker.remainingTicks() == Math.max(0, 9 - elapsed), "first impact ETA");
                test.assertTrue(marker.activeRemainingTicks() == (elapsed < 9 ? 0 : 12 - elapsed), "sustained ETA");
                test.assertTrue(marker.isRemoved() == (elapsed == 12), "last impact ends beam");
            }
        } finally {
            NeoForge.EVENT_BUS.unregister(join);
            level.getEntitiesOfClass(AbstractCannonProjectile.class, AABB.ofSize(target.add(0, 15, 0), 1, 25, 1))
                    .forEach(Entity::discard);
        }
        test.succeed();
    }

    @GameTest(template = EMPTY, batch = "flight_estimates")
    public static void estimatesUseCbcForcesAndProximity(GameTestHelper test) {
        var level = test.getLevel();
        Vec3 target = test.absolutePos(BlockPos.ZERO).above(25).getCenter();
        Vec3 origin = target.add(9, 56, 0);
        var ballistic = new StratagemLaunchSpec(56, 0, 1.5f, 0);
        int estimated = CbcProjectileLauncher.estimateTravelTicks(level, ammo("ap_shot"), ballistic, origin, target);
        var projectile = launch(test, "ap_shot", origin, target.subtract(origin), ballistic);
        try {
            int ticks = 0;
            while (projectile.getY() > target.y && ticks < 100) {
                projectile.tick();
                ticks++;
            }
            test.assertTrue(estimated == ticks, "CBC trajectory crossed target plane after " + ticks + ", estimated " + estimated);
        } finally {
            projectile.discard();
        }
        var proximity = new StratagemProjectileStackSpec.FuzeSpec(ResourceLocation.parse("createbigcannons:proximity_fuze"),
                Optional.empty(), Optional.of(8));
        var shell = new StratagemProjectileStackSpec(CBCStratagems.id("cluster_bomb"), 1, Optional.of(proximity),
                Optional.empty(), Optional.empty());
        var glide = GLIDE.withLaunchParameters(24, 0, 4, 0);
        test.assertTrue(CbcProjectileLauncher.estimateTravelTicks(level, shell, glide, target.add(0,24,0), target) == 4,
                "eight blocks of proximity lead remove two glide ticks");
        test.succeed();
    }

    @GameTest(template = EMPTY, batch = "eagle_approach")
    public static void eagleApproachOncePerRound(GameTestHelper test) {
        var level = test.getLevel();
        var flyby = CBCStratagems.id("eagle_flyby");
        var engine = CBCStratagems.id("eagle_engine");
        var entry = boundaryVolley(StratagemTrajectoryMode.FIXED, 1, 0);
        test.assertTrue(GLIDE.withIncomingSound(Optional.of(engine)).resolvedIncomingOffsetTicks() == -80
                && GLIDE.withIncomingSound(Optional.of(CBCStratagems.id("orbital_incoming"))).resolvedIncomingOffsetTicks() == -28,
                "automatic engine and generic leads");
        var launch = GLIDE.withIncomingSound(Optional.of(flyby)).withFireSound(Optional.of(engine)).withSoundOffsets(-16, Optional.empty());
        var plan = new StratagemFirePlan(List.of(new StratagemFireEntry(entry.projectileStack(), 0, 2, 2, 1, 0,
                entry.targeting(), entry.trajectory(), launch)));
        var target = test.absolutePos(BlockPos.ZERO).above(35).getCenter();
        var marker = new StratagemMarkerEntity(ModEntityTypes.STRATAGEM_MARKER.get(), level);
        marker.configure(definition(entry).id(), null, target, 0);
        var saved = marker.saveWithoutId(new CompoundTag());
        saved.putInt("total_countdown_ticks", 25);
        saved.put("fire_plan_snapshot", StratagemFirePlan.CODEC.encodeStart(NbtOps.INSTANCE, plan).getOrThrow());
        marker.load(saved);
        var heard = new ArrayList<ResourceLocation>();
        Consumer<ClientboundStratagemWorldSoundPacket> listener = event -> {
            var id = event.sound();
            if (id.equals(flyby) || id.equals(engine)) heard.add(id);
        };
        var observer = new AudioObserver(level, target, listener);
        try {
            for (int elapsed = 0; elapsed <= 47; elapsed++) {
                heard.clear();
                marker.tick();
                test.assertTrue(heard.equals(elapsed == 15 ? List.of(engine) : elapsed == 21 ? List.of(flyby) : List.of()), "one engine and one flyby per round at " + elapsed);
            }
        } finally {
            observer.close();
            level.getEntitiesOfClass(AbstractCannonProjectile.class, AABB.ofSize(target.add(0, 16, 0), 1, 1, 1))
                    .forEach(Entity::discard);
        }
        test.succeed();
    }

    private static void checkShortCountdown(GameTestHelper test) {
        var level = test.getLevel();
        var target = test.absolutePos(BlockPos.ZERO).above(30).getCenter();
        var base = boundaryVolley(StratagemTrajectoryMode.FIXED, 1, 0);
        var launch = GLIDE.withLaunchParameters(60, 0, 2, 0);
        var volley = new StratagemFireEntry(base.projectileStack(), 0, 2, 4, 1, 0, base.targeting(), base.trajectory(), launch);
        var marker = new StratagemMarkerEntity(ModEntityTypes.STRATAGEM_MARKER.get(), level);
        marker.configure(definition(base).id(), null, target, 0);
        var state = marker.saveWithoutId(new CompoundTag());
        state.putInt("total_countdown_ticks", 1);
        state.put("fire_plan_snapshot", StratagemFirePlan.CODEC.encodeStart(NbtOps.INSTANCE, definition(volley).firePlan()).getOrThrow());
        marker.load(state);
        for (int tick = 0; tick <= 25; tick++) {
            marker.tick();
            test.assertTrue(marker.remainingTicks() == (tick == 0 ? 1 : 0), "configured countdown at " + tick);
            test.assertTrue(marker.arrivalTicks() == (tick >= 1 && tick <= 20 ? tick : 0), "arrival at " + tick);
            test.assertTrue(marker.activeRemainingTicks() == (tick >= 21 ? 25 - tick : 0), "active at " + tick);
            test.assertTrue(marker.isRemoved() == (tick == 25), "final impact retires beam at " + tick);
        }
        var shots = level.getEntitiesOfClass(AbstractCannonProjectile.class, AABB.ofSize(target.add(0, 60, 0), 1, 1, 1));
        test.assertTrue(shots.size() == 2, "both long-flight launches clamp to deployment");
        shots.forEach(Entity::discard);
    }

    @GameTest(template = EMPTY, batch = "post_impact_audio")
    public static void positiveOffsetsSurviveMarkerRemoval(GameTestHelper test) {
        var level = test.getLevel();
        var point = test.absolutePos(BlockPos.ZERO).above(30).getCenter();
        var entry = boundaryVolley(StratagemTrajectoryMode.FIXED, 1, 0);
        var fire = ResourceLocation.parse("test:late_fire");
        var incoming = ResourceLocation.parse("test:late_incoming");
        var launch = GLIDE.withFireSound(Optional.of(fire)).withIncomingSound(Optional.of(incoming))
                .withSoundOffsets(12, Optional.of(7));
        var plan = new StratagemFirePlan(List.of(new StratagemFireEntry(entry.projectileStack(), 0, 1, 0, 1, 0, entry.targeting(), entry.trajectory(), launch)));
        var marker = new StratagemMarkerEntity(ModEntityTypes.STRATAGEM_MARKER.get(), level);
        marker.configure(definition(entry).id(), null, point, 0);
        var saved = marker.saveWithoutId(new CompoundTag());
        saved.putInt("total_countdown_ticks", 0);
        saved.put("fire_plan_snapshot", StratagemFirePlan.CODEC.encodeStart(NbtOps.INSTANCE, plan).getOrThrow());
        marker.load(saved);
        var heard = new ArrayList<String>();
        long now = level.getGameTime();
        Consumer<ClientboundStratagemWorldSoundPacket> listener = event -> {
            var id = event.sound();
            if (id.equals(fire)) {
                test.assertTrue(event.pos().equals(point.add(0, launch.spawnHeight(), 0)),
                        "queued fire sound retains the sky launch position");
                test.assertTrue(event.profile() == WorldSoundCurve.FIRE && event.profile().radius == 640,
                        "queued custom fire sound reaches 640 blocks");
            }
            if (id.equals(incoming)) {
                test.assertTrue(event.profile() == WorldSoundCurve.INCOMING && event.profile().radius == 384,
                        "custom incoming sound reaches 384 blocks");
            }
            if (id.equals(fire) || id.equals(incoming)) heard.add(id.getPath() + "@" + (level.getGameTime() - now));
        };
        var observer = new AudioObserver(level, point, listener);
        marker.tick();
        var restored = new StratagemMarkerEntity(ModEntityTypes.STRATAGEM_MARKER.get(), level);
        restored.load(marker.saveWithoutId(new CompoundTag()));
        marker.discard();
        for (int t = 1; t <= 8; t++) restored.tick();
        test.assertTrue(restored.isRemoved(), "marker retires at impact");
        test.runAfterDelay(9, () -> {
            observer.close();
            test.assertTrue(heard.equals(List.of("late_fire@4", "late_incoming@7")), "post-impact cues " + heard);
            test.succeed();
        });
    }

    private static StratagemFireEntry boundaryVolley(StratagemTrajectoryMode mode, int bearings, double distance) {
        var trajectory = new StratagemTrajectorySpec(mode, 0, 0, distance, distance, 0.1, bearings, 1, false);
        return new StratagemFireEntry(ammo("ap_autocannon_round"), 0, 1, 0, 1, 0,
                StratagemTargetingSpec.DEFAULT, trajectory, GLIDE);
    }

    @GameTest(template = EMPTY)
    public static void tracerAndSubTickVolley(GameTestHelper test) {
        var path = StratagemTargetingSpec.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString("""
                {"type":"vector_path","end_offset_x":8,"path_speed":20}
                """)).getOrThrow();
        var trajectory = StratagemTrajectorySpec.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString("""
                {"mode":"fixed","spawn_distance":0}
                """)).getOrThrow();
        var round = ammo("ap_autocannon_round");
        test.assertTrue(CbcProjectileCatalog.tracerItemIds().equals(List.of(TIP)), "CBC recipe tracer catalog");
        for (var id : List.of(ResourceLocation.withDefaultNamespace("stone"), ResourceLocation.withDefaultNamespace("stick"), TIP)) {
            var stack = new StratagemProjectileStackSpec(round.id(), 1, Optional.empty(),
                    Optional.of(new StratagemProjectileStackSpec.TracerSpec(id)), Optional.empty());
            var volley = new StratagemFireEntry(stack, 0, 4, 0.25, 1, 0, path, trajectory, GLIDE);
            var errors = StratagemValidator.validateDefinitionMessages(definition(volley));
            if (!id.equals(TIP)) {
                test.assertTrue(errors.size() == 1 && errors.getFirst().getString().contains(id.toString()), "reject tracer " + id);
                continue;
            }
            test.assertTrue(errors.isEmpty(), "registered tracer accepted");
            for (double invalid : new double[]{-0.01, 6000.01, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY}) {
                test.assertTrue(!StratagemValidator.validateDefinitionMessages(definition(volley.withTiming(0, 1, invalid, 1, 0))).isEmpty(),
                        "reject invalid shot interval " + invalid);
            }

            // Restore a marker with a volley snapshot, then exercise its normal single-tick dispatch.
            var marker = new StratagemMarkerEntity(ModEntityTypes.STRATAGEM_MARKER.get(), test.getLevel());
            var origin = Vec3.atCenterOf(test.absolutePos(BlockPos.ZERO).above(30));
            marker.configure(definition(volley).id(), null, origin, 0);
            var saved = marker.saveWithoutId(new CompoundTag());
            saved.putInt("total_countdown_ticks", 0);
            saved.put("fire_plan_snapshot", StratagemFirePlan.CODEC.encodeStart(NbtOps.INSTANCE, definition(volley).firePlan()).getOrThrow());
            marker.load(saved);
            marker.tick();
            var spawn = origin.add(0, GLIDE.spawnHeight(), 0);
            var shots = test.getLevel().getEntitiesOfClass(AbstractCannonProjectile.class, AABB.ofSize(spawn, 4, 2, 2));
            test.assertTrue(shots.size() == 4, "four launches in one marker tick");
            shots.sort(Comparator.comparingDouble(AbstractCannonProjectile::getX));
            for (int i = 0; i < shots.size(); i++) {
                var shot = shots.get(i);
                test.assertTrue(shot.position().distanceTo(spawn.add(i * 0.25, 0, 0)) < 1e-8, "fractional path position " + i);
                assertFlags(test, shot, GLIDE);
                shot.discard();
            }
            marker.discard();
        }
        test.succeed();
    }

    @GameTest(template = EMPTY)
    public static void cbcLaunchModifiers(GameTestHelper test) {
        var origin = Vec3.atCenterOf(test.absolutePos(BlockPos.ZERO).above(25));
        var ballistic = new StratagemLaunchSpec(16, 0, 2, 0);
        for (String type : List.of("ap_shot", "ap_autocannon_round")) {
            for (var spec : List.of(ballistic, GLIDE, GLIDE.withModifiers(StratagemMotionMode.GLIDE, false, true, StratagemImpactEffect.NONE))) {
                var shot = launch(test, type, origin, new Vec3(1, 0, 0), spec);
                assertFlags(test, shot, spec);
                var replica = (AbstractCannonProjectile) shot.getType().create(test.getLevel());
                replica.load(shot.saveWithoutId(new CompoundTag()));
                assertFlags(test, replica, spec);
                ((CbcLaunchModifiers) replica).cbcStratagems$apply(StratagemLaunchSpec.DEFAULT);
                var values = shot.getEntityData().getNonDefaultValues();
                if (values != null) {
                    var buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), test.getLevel().registryAccess(), ConnectionType.NEOFORGE);
                    try {
                        ClientboundSetEntityDataPacket.STREAM_CODEC.encode(buf, new ClientboundSetEntityDataPacket(shot.getId(), values));
                        replica.getEntityData().assignValues(ClientboundSetEntityDataPacket.STREAM_CODEC.decode(buf).packedItems());
                    } finally {
                        buf.release();
                    }
                }
                assertFlags(test, replica, spec);
                shot.tick();
                if (spec.motionMode() == StratagemMotionMode.GLIDE) {
                    test.assertTrue(shot.position().distanceTo(origin.add(2, 0, 0)) < 1e-7, type + " glides on launch vector");
                    var hit = new ClientboundPlayBlockHitEffectPacket(Blocks.STONE.defaultBlockState(), shot.getType(),
                            false, true, 1, 2, 3, -2, 0, 0);
                    var packet = new CbcBlockImpactPacket(hit, spec.impactEffect());
                    var buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), test.getLevel().registryAccess(), ConnectionType.NEOFORGE);
                    try {
                        CbcBlockImpactPacket.STREAM_CODEC.encode(buf, packet);
                        test.assertTrue(packet.equals(CbcBlockImpactPacket.STREAM_CODEC.decode(buf)) && !buf.isReadable(), "impact wire round trip");
                    } finally {
                        buf.release();
                    }
                } else {
                    test.assertTrue(shot.getY() < origin.y && shot.getDeltaMovement().y < 0, type + " retains CBC gravity");
                }
                shot.discard();
            }
        }
        verifyGrazingImpact(test, BlockPos.containing(origin));
        test.succeed();
    }

    @GameTest(template = EMPTY)
    public static void granularPenetration(GameTestHelper test) {
        var level = test.getLevel();
        BlockPos wall = test.absolutePos(BlockPos.ZERO).above(40);
        Vec3 spawn = Vec3.atCenterOf(wall.west(2));
        var base = GLIDE.withLaunchParameters(16, 0, 4, 0);
        var zero = base.withModifiers(StratagemMotionMode.GLIDE, false, false, StratagemImpactEffect.NONE)
                .withBallistics(Optional.of(0F), Optional.empty(), Optional.empty());
        var none = Optional.<Float>empty();
        for (float invalid : new float[]{-0.01F, 128.01F, Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY}) {
            var value = Optional.of(invalid);
            for (var spec : List.of(base.withBallistics(value, none, none), base.withBallistics(none, value, none),
                    base.withBallistics(none, none, value))) {
                var entry = new StratagemFireEntry(ammo("ap_shot"), 0, 1, 0, 1, 0, StratagemTargetingSpec.DEFAULT,
                        StratagemTrajectorySpec.DEFAULT, spec);
                test.assertTrue(StratagemValidator.validateDefinitionMessages(definition(entry)).size() == 1, "reject " + spec);
            }
        }

        try {
            for (String type : List.of("ap_shot", "ap_autocannon_round")) {
                level.setBlockAndUpdate(wall, Blocks.IRON_BLOCK.defaultBlockState());
                var shot = reloadProjectile(test, launch(test, type, spawn, new Vec3(1, 0, 0), zero));
                test.assertTrue(shot.getProjectileMass() == 0, type + " mass survives save");
                shot.tick();
                test.assertTrue(Math.abs(shot.getX() - wall.getX()) < 1e-6 && level.getBlockState(wall).is(Blocks.IRON_BLOCK)
                        && shot.massLost == 0, type + " stopped at the first surface");
                shot.tick();
                test.assertTrue(shot.isRemoved() || shot.isInGround(), type + " remains stopped");
                shot.discard();
            }

            // CBC autocannon rounds transfer momentum to the hit block and expire.
            for (float penetration : List.of(0F, 128F)) {
                level.setBlockAndUpdate(wall, Blocks.OBSIDIAN.defaultBlockState());
                var spec = base.withBallistics(Optional.of(64F), Optional.of(penetration), Optional.of(0F));
                var shot = reloadProjectile(test, launch(test, "ap_autocannon_round", spawn, new Vec3(1, 0, 0), spec));
                shot.tick();
                test.assertTrue(level.getBlockState(wall).isAir() == (penetration > 0), "autocannon armor response " + penetration);
                shot.discard();
            }

            float fragile = fireThroughObsidian(test, wall, base, 0, 0, 1);
            float tough = fireThroughObsidian(test, wall, base, 0, 128, 3);
            float boosted = fireThroughObsidian(test, wall, base, 128, 128, 3);
            test.assertTrue(fragile > 0 && boosted > tough, "penetration reduces actual CBC mass loss at equal toughness");
            var ordinary = launch(test, "ap_shot", spawn, new Vec3(1, 0, 0), base);
            test.assertTrue(ordinary.getProjectileMass() == 8, "unmodified AP shot retains CBC mass");
            ordinary.discard();
        } finally {
            for (int i = 0; i < 3; i++) level.removeBlock(wall.east(i), false);
        }
        test.succeed();
    }

    private static float fireThroughObsidian(GameTestHelper test, BlockPos wall, StratagemLaunchSpec base,
                                         float penetration, float toughness, int expectedDepth) {
        var level = test.getLevel();
        // Obsidian survives CBC's impact explosion, so missing blocks measure direct penetration.
        for (int i = 0; i < 3; i++) level.setBlockAndUpdate(wall.east(i), Blocks.OBSIDIAN.defaultBlockState());
        var spec = base.withBallistics(Optional.of(64F), Optional.of(penetration), Optional.of(toughness));
        var shot = reloadProjectile(test, launch(test, "ap_shot", Vec3.atCenterOf(wall.west()), new Vec3(1, 0, 0), spec));
        test.assertTrue(shot.getProjectileMass() == 64, "initial mass override");
        shot.tick();
        for (int i = 0; i < 3; i++) {
            test.assertTrue(level.getBlockState(wall.east(i)).isAir() == (i < expectedDepth), "expected obsidian penetration depth " + expectedDepth + " at block " + i);
        }
        float remaining = shot.getProjectileMass();
        test.assertTrue(remaining < 64, "impact consumes mass");
        shot = reloadProjectile(test, shot);
        test.assertTrue(remaining == shot.getProjectileMass(), "reload preserves spent mass");
        shot.tick();
        test.assertTrue(shot.isRemoved() == (expectedDepth == 1), "CBC shatter outcome after reload");
        shot.discard();
        return remaining;
    }

    private static AbstractCannonProjectile reloadProjectile(GameTestHelper test, AbstractCannonProjectile shot) {
        var copy = (AbstractCannonProjectile) shot.getType().create(test.getLevel());
        copy.load(shot.saveWithoutId(new CompoundTag()));
        shot.discard();
        return copy;
    }

    @GameTest(template = EMPTY)
    public static void lockedOriginsAndFireSounds(GameTestHelper test) {
        var level = test.getLevel();
        var markerPos = Vec3.atCenterOf(test.absolutePos(BlockPos.ZERO).above(30));
        var cbc = ResourceLocation.parse("createbigcannons:fire_big_cannon");
        for (String name : List.of("fire_big_cannon", "fire_autocannon", "fire_machine_gun", "fire_drop_mortar")) {
            var id = ResourceLocation.fromNamespaceAndPath("createbigcannons", name);
            var sound = BuiltInRegistries.SOUND_EVENT.getOptional(id).orElseThrow();
            test.assertTrue(sound.getRange(24F) == 384F, id + " reaches 384 blocks");
        }
        var custom = ResourceLocation.parse("testpack:cannon/overhead");
        var volley = lockedVolley(StratagemOriginLock.VOLLEY, 512, 0, Optional.of(cbc));
        var strike = lockedVolley(StratagemOriginLock.STRIKE, 512, 0, Optional.of(custom));
        var other = lockedVolley(StratagemOriginLock.STRIKE, 8, 0, Optional.of(custom));
        var scattered = lockedVolley(StratagemOriginLock.STRIKE, 8, 2, Optional.empty());
        var plan = new StratagemFirePlan(List.of(volley, volley, strike, other, scattered));
        var marker = new StratagemMarkerEntity(ModEntityTypes.STRATAGEM_MARKER.get(), level);
        marker.configure(definition(volley).id(), null, markerPos, 0);
        var state = marker.saveWithoutId(new CompoundTag());
        state.putInt("total_countdown_ticks", 0);
        state.put("fire_plan_snapshot", StratagemFirePlan.CODEC.encodeStart(NbtOps.INSTANCE, plan).getOrThrow());
        marker.load(state);
        var bases = checkBurst(test, marker, cbc, custom);
        var restored = new StratagemMarkerEntity(ModEntityTypes.STRATAGEM_MARKER.get(), level);
        restored.load(marker.saveWithoutId(new CompoundTag()));
        marker.discard();
        test.startSequence().thenExecuteAfter(1, () ->
                test.assertTrue(bases.equals(checkBurst(test, restored, cbc, custom)), "exact lock coordinates survive marker NBT"))
                .thenExecuteAfter(1, () ->
                        test.assertTrue(bases.equals(checkBurst(test, restored, cbc, custom)), "repeat uses locks and sounds play again next tick"))
                .thenSucceed();
    }

    private static StratagemFireEntry lockedVolley(StratagemOriginLock lock, int height, double scatter, Optional<ResourceLocation> sound) {
        var area = StratagemTargetingSpec.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString("""
                {"type":"random_area","radius":5}
                """)).getOrThrow();
        var fixed = StratagemTrajectorySpec.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString("""
                {"mode":"fixed","spawn_bearing_degrees":90,"spawn_distance":3}
                """)).getOrThrow();
        var spec = GLIDE.withLaunchParameters(height, scatter, 2, 0).withOriginLock(lock).withFireSound(sound);
        return new StratagemFireEntry(ammo("ap_autocannon_round"), 0, 4, 0.25, 3, 1, area, fixed, spec);
    }

    private static List<Vec3> checkBurst(GameTestHelper test, StratagemMarkerEntity marker, ResourceLocation cbc, ResourceLocation custom) {
        var shots = new ArrayList<AbstractCannonProjectile>();
        var sounds = new ArrayList<ClientboundStratagemWorldSoundPacket>();
        Consumer<EntityJoinLevelEvent> join = event -> {
            if (event.getEntity() instanceof AbstractCannonProjectile shot) shots.add(shot);
        };
        Consumer<ClientboundStratagemWorldSoundPacket> sound = event -> {
            if (List.of(cbc, custom).contains(event.sound())) sounds.add(event);
        };
        NeoForge.EVENT_BUS.addListener(EntityJoinLevelEvent.class, join);
        var observer = new AudioObserver(test.getLevel(), marker.position(), sound);
        try {
            boolean first = marker.saveWithoutId(new CompoundTag()).getInt("next_scheduled_shot_index") == 0;
            marker.tick();
            test.assertTrue(shots.size() == 20, "five interleaved four-shot bursts");
            var bases = List.of(shots.get(0).position(), shots.get(1).position(), shots.get(2).position());
            test.assertTrue(!bases.get(0).equals(bases.get(1)), "identical volley definitions have distinct indexed origins");
            test.assertTrue(bases.get(2).y == test.getLevel().getMaxBuildHeight() - 1, "strike locks a build-height clamped origin");
            for (int i = 0; i < shots.size(); i++) {
                var shot = shots.get(i);
                int volley = i % 5;
                Vec3 base = bases.get(Math.min(2, volley));
                if (volley == 4) {
                    double distance = shot.position().distanceTo(base);
                    test.assertTrue(shot.getY() == base.y && distance > 0 && distance <= 2, "scatter around shared strike origin");
                } else {
                    test.assertTrue(shot.position().equals(base), "exact launch position " + i);
                }
                Vec3 velocity = shot.getDeltaMovement();
                Vec3 target = shot.position().add(velocity.scale((marker.getY() - shot.getY()) / velocity.y));
                test.assertTrue(target.distanceTo(marker.position()) <= 5.00001, "aim at random_area on target plane");
                if (first && i < 3) {
                    test.assertTrue(Math.abs(base.x - target.x - 3) < 1e-6 && Math.abs(base.z - target.z) < 1e-6,
                            "first target plus fixed horizontal offset sets base");
                }
                if (i >= 5 && volley < 4) {
                    test.assertTrue(!velocity.equals(shots.get(i - 5).getDeltaMovement()), "shot independently acquires a target");
                }
            }
            test.assertTrue(sounds.size() == 2, "one playback per sound ID across all volleys in the tick");
            for (int i = 0; i < 2; i++) {
                var event = sounds.get(i);
                var id = i == 0 ? cbc : custom;
                test.assertTrue(event.sound().equals(id) && event.pos().equals(bases.get(i * 2)),
                        "sound originates at the successful shot " + id);
                test.assertTrue(event.profile() == WorldSoundCurve.FIRE && event.profile().radius == 640,
                        "immediate fire sound reaches 640 blocks: " + id);
                test.assertTrue(event.pitch() >= 0.94F && event.pitch() <= 1.06F,
                        "directional launch sound pitch");
            }
            return bases;
        } finally {
            NeoForge.EVENT_BUS.unregister(join);
            observer.close();
            shots.forEach(Entity::discard);
        }
    }

    private static void verifyGrazingImpact(GameTestHelper test, BlockPos surface) {
        var bounceChance = CBCConfigs.server().munitions.baseProjectileBounceChance;
        double previous = bounceChance.get();
        var level = test.getLevel();
        var previousState = level.getBlockState(surface);
        try {
            // At this angle CBC's iron/AP bounce bonus makes the control's probability exceed one.
            bounceChance.set(1.0);
            for (boolean noRicochet : List.of(false, true)) {
                level.setBlockAndUpdate(surface, Blocks.IRON_BLOCK.defaultBlockState());
                var spawn = Vec3.atBottomCenterOf(surface).add(-0.5, 1.015625, 0);
                var spec = GLIDE.withModifiers(StratagemMotionMode.GLIDE, false, noRicochet, StratagemImpactEffect.NONE);
                var shot = launch(test, "ap_shot", spawn, new Vec3(1, -0.0625, 0), spec);
                shot.tick();
                shot.tick();
                if (noRicochet) {
                    test.assertTrue(shot.isInGround() && shot.getDeltaMovement().lengthSqr() == 0, "no ricochet stops on iron");
                } else {
                    test.assertTrue(shot.getDeltaMovement().y > 0, "CBC control actually reflected off iron");
                }
                shot.discard();
            }
        } finally {
            level.setBlockAndUpdate(surface, previousState);
            bounceChance.set(previous);
        }
    }

    private static AbstractCannonProjectile launch(GameTestHelper test, String type, Vec3 origin, Vec3 direction, StratagemLaunchSpec spec) {
        var result = CbcProjectileLauncher.launch(test.getLevel(), ammo(type), origin, origin.add(direction), spec, null);
        test.assertTrue(result == CbcProjectileLaunchResult.SUCCESS, "launch " + type);
        var entities = test.getLevel().getEntitiesOfClass(AbstractCannonProjectile.class, AABB.ofSize(origin, 0.1, 0.1, 0.1));
        test.assertTrue(entities.size() == 1, "single projectile at origin");
        return entities.getFirst();
    }

    private static void assertFlags(GameTestHelper test, AbstractCannonProjectile projectile, StratagemLaunchSpec spec) {
        var flags = (CbcLaunchModifiers) projectile;
        test.assertTrue(flags.cbcStratagems$glides() == (spec.motionMode() == StratagemMotionMode.GLIDE)
                && flags.cbcStratagems$smokeTrail() == spec.smokeTrail()
                && flags.cbcStratagems$noRicochet() == spec.noRicochet()
                && flags.cbcStratagems$impactEffect() == spec.impactEffect(), "launch modifiers " + spec);
    }
}
