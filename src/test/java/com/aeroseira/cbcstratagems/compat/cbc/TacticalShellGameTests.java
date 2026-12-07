package com.aeroseira.cbcstratagems.compat.cbc;

import com.aeroseira.cbcstratagems.CBCStratagems;
import com.aeroseira.cbcstratagems.entity.StratagemMarkerEntity;
import com.aeroseira.cbcstratagems.destruction.StrikeDestructionGameTests;
import com.aeroseira.cbcstratagems.registry.ModEntityTypes;
import com.aeroseira.cbcstratagems.stratagem.StratagemProjectileStackSpec;
import com.aeroseira.cbcstratagems.stratagem.StratagemRegistry;
import com.aeroseira.cbcstratagems.stratagem.StratagemFireEntry;
import com.aeroseira.cbcstratagems.stratagem.StratagemFirePlan;
import com.aeroseira.cbcstratagems.stratagem.StratagemOriginLock;
import com.aeroseira.cbcstratagems.stratagem.StratagemTargetingSpec;
import net.minecraft.nbt.NbtOps;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.PlayLevelSoundEvent;
import net.neoforged.neoforge.event.level.ExplosionEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("minecraft")
@PrefixGameTestTemplate(false)
public final class TacticalShellGameTests {
    private static final String ARENA = "cbc_stratagems/destruction_arena";

    private static void fill(GameTestHelper test, BlockPos a, BlockPos b, Block block) {
        for (var p : BlockPos.betweenClosed(a, b)) test.getLevel().setBlock(p, block.defaultBlockState(), 2);
    }

    private static Mob mob(GameTestHelper test, EntityType<? extends Mob> type, Vec3 feet) {
        var mob = type.create(test.getLevel());
        mob.moveTo(feet);
        mob.setNoAi(true);
        mob.setNoGravity(true);
        test.getLevel().addFreshEntity(mob);
        return mob;
    }

    private static StrikeShellProjectile shoot(GameTestHelper test, String shell, Vec3 from, Vec3 to) {
        var spec = new StratagemProjectileStackSpec(CBCStratagems.id(shell), 1, Optional.empty(), Optional.empty(), Optional.empty());
        test.assertTrue(CbcProjectileLauncher.launch(test.getLevel(), spec, from, to, 12, 0, null)
                == CbcProjectileLaunchResult.SUCCESS, "launch " + shell);
        return test.getLevel().getEntitiesOfClass(StrikeShellProjectile.class, new AABB(from, from).inflate(1)).getFirst();
    }

    @GameTest(template = ARENA, batch = "cluster_bomb", skyAccess = true)
    public static void clusterBombCascade(GameTestHelper test) {
        var base = test.absolutePos(new BlockPos(32, 16, 32));
        fill(test, base.offset(-16,0,-16), base.offset(16,0,16), Blocks.STONE);
        var victims = new ArrayList<Mob>();
        for (var offset : List.of(base.east(10), base.west(9), base.south(11), base.north(8)))
            victims.add(mob(test, EntityType.HUSK, Vec3.atBottomCenterOf(offset.above())));
        var cover = List.of(Blocks.GLASS, Blocks.OAK_LEAVES, Blocks.OAK_FENCE, Blocks.OAK_PLANKS);
        for (int i=0; i<cover.size(); i++) fill(test, base.above().east(i+1), base.above().east(i+1), cover.get(i));
        var claimed = base.above().west();
        fill(test, claimed, claimed, Blocks.GLASS);
        var survivor = mob(test, EntityType.HUSK, Vec3.atBottomCenterOf(claimed.west()));
        var times = new HashSet<Long>();
        var centers = new ArrayList<Vec3>();
        long start = test.getLevel().getGameTime();
        Consumer<ExplosionEvent.Detonate> filter = e -> {
            if (e.getLevel() != test.getLevel() || e.getExplosion().center().distanceToSqr(base.getCenter()) > 24*24) return;
            times.add(test.getLevel().getGameTime() - start);
            centers.add(e.getExplosion().center());
            e.getAffectedBlocks().remove(claimed);
            e.getAffectedEntities().remove(survivor);
        };
        NeoForge.EVENT_BUS.addListener(ExplosionEvent.Detonate.class, filter);
        var point = Vec3.atBottomCenterOf(base.above());
        shoot(test, "cluster_bomb", point.add(0,8,0), point).tick();
        test.runAfterDelay(22, () -> {
            NeoForge.EVENT_BUS.unregister(filter);
            test.assertTrue(centers.size() == com.aeroseira.cbcstratagems.registry.ModConfigs.BOMBLET_COUNT.get()
                    && times.stream().allMatch(t -> t >= 1 && t <= 5) && times.size() < centers.size(),
                    "all bomblets detonate in five ticks with overlapping hits: " + times);
            boolean east = false, west = false;
            for (int i = 1; i < centers.size(); i++) {
                double dx = centers.get(i).x - centers.get(i - 1).x;
                east |= dx > 0;
                west |= dx < 0;
            }
            test.assertTrue(east && west && victims.stream().noneMatch(Mob::isAlive), "scattered swarm hits across the footprint");
            for (int i=0; i<cover.size(); i++) test.assertTrue(test.getLevel().isEmptyBlock(base.above().east(i+1)), "clear " + cover.get(i));
            test.assertTrue(test.getLevel().getBlockState(claimed).is(Blocks.GLASS) && survivor.getHealth() == survivor.getMaxHealth(), "filtered block and mob");
            for (var pos : BlockPos.betweenClosed(base.offset(-16,0,-16), base.offset(16,0,16)))
                test.assertTrue(test.getLevel().getBlockState(pos).is(Blocks.STONE), "preserve cluster floor");
            test.succeed();
        });
    }

    @GameTest(template = ARENA, batch = "airburst_cone", skyAccess = true)
    public static void airburstShellCover(GameTestHelper test) {
        var base = test.absolutePos(new BlockPos(35, 16, 32));
        fill(test, base.offset(-19,0,-19), base.offset(19,0,19), Blocks.STONE);
        fill(test, base.offset(4,4,-4), base.offset(13,4,4), Blocks.STONE);
        var point = Vec3.atBottomCenterOf(base.above());
        for (boolean ground : List.of(false,true)) {
            var open = mob(test, EntityType.HUSK, point.add(-15,0,0));
            var shielded = mob(test, EntityType.HUSK, point.add(9,0,0));
            var glass = base.above().west(5);
            fill(test, glass, glass, Blocks.GLASS);
            var projectile = shoot(test, "airburst_shell", point.add(0,9,0), point);
            if (ground) projectile.tick();
            else projectile.detonate(point.add(0,8,0));
            projectile.discard();
            test.assertTrue(!open.isAlive() && shielded.getHealth()==shielded.getMaxHealth(), "downward cone and roof, ground=" + ground);
            test.assertTrue(test.getLevel().isEmptyBlock(glass) && test.getLevel().getBlockState(glass.below()).is(Blocks.STONE), "strip glass and preserve ground");
            shielded.discard();
            open.discard();
        }
        StrikeDestructionGameTests.verifyHighAirburstHitsGroundAndLivingTargets(test);
        test.succeed();
    }

    @GameTest(template = ARENA, batch = "railcannon_impact", skyAccess = true)
    public static void railcannonEntityAndBlockContact(GameTestHelper test) {
        var base = test.absolutePos(new BlockPos(35, 16, 35));
        var point = Vec3.atBottomCenterOf(base.above());
        for (boolean direct : List.of(true,false)) {
            fill(test, base.offset(-4,-2,-4), base.offset(4,0,4), Blocks.STONE);
            fill(test, base.below(), base.below(), Blocks.OBSIDIAN);
            var warden = mob(test, EntityType.WARDEN, point.add(direct ? 0 : 1.5,0,0));
            test.assertTrue(warden.getHealth() == 500, "full-health Warden");
            if (direct) shoot(test,"railcannon_apfsds", point.add(-8,1.4,0), point.add(0,1.4,0)).tick();
            else shoot(test,"railcannon_apfsds", point.add(0,7,0), point).tick();
            test.assertTrue(!warden.isAlive(), "kinetic hit, direct=" + direct);
            test.assertTrue(test.getLevel().getBlockState(base.below()).is(Blocks.OBSIDIAN), "protected scar floor");
            if (!direct) test.assertTrue(test.getLevel().isEmptyBlock(base), "kinetic entry hole");
            for (var pos : BlockPos.betweenClosed(base.offset(-4,-2,-4),base.offset(4,0,4)))
                if (pos.distSqr(base)>4) test.assertTrue(test.getLevel().getBlockState(pos).is(Blocks.STONE), "bounded scar");
            warden.discard();
        }
        test.succeed();
    }

    @GameTest(template = ARENA, batch = "railcannon_audio", skyAccess = true)
    public static void railcannonLockAndChargeSounds(GameTestHelper test) {
        var level = test.getLevel();
        var point = test.absolutePos(new BlockPos(35,16,35)).getCenter();
        var target = mob(test, EntityType.HUSK, point.add(2,0,0));
        var marker = new StratagemMarkerEntity(ModEntityTypes.STRATAGEM_MARKER.get(), level);
        marker.configure(CBCStratagems.id("orbital_railcannon_strike"), null, point, 0);
        var saved = marker.saveWithoutId(new CompoundTag());
        saved.putInt("remaining_ticks", 37);
        saved.putInt("total_countdown_ticks", 37);
        marker.load(saved);
        var heard = new ArrayList<String>();
        Consumer<PlayLevelSoundEvent.AtPosition> listener = event -> {
            if (event.getSound() != null) heard.add(event.getSound().value().getLocation().toString());
        };
        var lock = "cbc_stratagems:railcannon_lock";
        var charge = "cbc_stratagems:railcannon_charge";
        NeoForge.EVENT_BUS.addListener(PlayLevelSoundEvent.AtPosition.class, listener);
        try {
            marker.tick();
            test.assertTrue(marker.lockShot() >= 0 && target == marker.lockedEntity(), "client tracking cue has target and shot");
            marker.tick();
            marker.tick();
            test.assertTrue(!heard.contains(charge), "lock sweep owns the charge window");
            var restored = new StratagemMarkerEntity(ModEntityTypes.STRATAGEM_MARKER.get(), level);
            restored.load(marker.saveWithoutId(new CompoundTag()));
            restored.tick();
            target.discard();
            restored.tick();
            mob(test, EntityType.HUSK, point.add(3,0,0));
            restored.tick();
            test.assertTrue(restored.lockedEntity() != null && !heard.contains(lock) && !heard.contains(charge),
                    "client tracks reacquisition without duplicate server voices");
        } finally {
            NeoForge.EVENT_BUS.unregister(listener);
        }
        test.succeed();
    }

    @GameTest(template = ARENA, batch = "auto_lock_volley", skyAccess = true)
    public static void autoLockVolleyPreservesPreparedScatter(GameTestHelper test) {
        var level = test.getLevel();
        var point = test.absolutePos(new BlockPos(35, 76, 35)).getCenter();
        var id = CBCStratagems.id("orbital_railcannon_strike");
        var rail = StratagemRegistry.get(id).orElseThrow().firePlan().volleys().getFirst();
        var launch = rail.launch().withOriginLock(StratagemOriginLock.VOLLEY).withLaunchParameters(60, 3, 28, 4);
        var entry = new StratagemFireEntry(rail.projectileStack(), 0, 1, 0, 1, 0, rail.targeting(), rail.trajectory(), launch);
        var marker = new StratagemMarkerEntity(ModEntityTypes.STRATAGEM_MARKER.get(), level);
        marker.configure(id, null, point, 90);
        var tag = marker.saveWithoutId(new CompoundTag());
        tag.put("fire_plan_snapshot", StratagemFirePlan.CODEC.encodeStart(NbtOps.INSTANCE, new StratagemFirePlan(List.of(entry))).getOrThrow());
        tag.putInt("elapsed_ticks", 35);
        marker.load(tag);
        marker.tick();
        var origin = marker.lockOrigin();
        test.assertTrue(marker.lockedEntity() == null && origin != null, "prepare fallback while searching");
        var saved = marker.saveWithoutId(new CompoundTag());
        test.assertTrue(saved.getList("volley_origins", net.minecraft.nbt.Tag.TAG_COMPOUND).size() == 1, "volley base saved");
        var restored = new StratagemMarkerEntity(ModEntityTypes.STRATAGEM_MARKER.get(), level);
        restored.load(saved);
        var mob = mob(test, EntityType.HUSK, point.add(4, 0, -5));
        restored.tick();
        test.assertTrue(origin.equals(restored.lockOrigin()) && restored.lockedEntity() == mob, "keep scattered point on acquisition");
        restored.tick();
        var shots = level.getEntitiesOfClass(StrikeShellProjectile.class, new AABB(origin, origin).inflate(1));
        test.assertTrue(shots.size() == 1 && shots.getFirst().position().equals(origin), "fire from prepared volley origin");
        Vec3 expectedDirection = mob.getBoundingBox().getCenter().subtract(origin).normalize();
        test.assertTrue(shots.getFirst().getDeltaMovement().normalize().distanceToSqr(expectedDirection) < 1e-12,
                "angular spread cannot deflect an acquired shot from its laser");
        shots.getFirst().discard();
        mob.discard();
        test.succeed();
    }

    private static int railLaunchTick(GameTestHelper test, Vec3 point) {
        var rail = StratagemRegistry.get(CBCStratagems.id("orbital_railcannon_strike")).orElseThrow();
        var volley = rail.firePlan().volleys().getFirst();
        var level = test.getLevel();
        var origin = point.add(volley.trajectory().fixedSpawnOffset(0));
        origin = new Vec3(origin.x, Math.min(level.getMaxBuildHeight() - 1, point.y + volley.launch().spawnHeight()), origin.z);
        return rail.countdownTicks() + 20 - CbcProjectileLauncher.estimateTravelTicks(level,
                volley.projectileStack(), volley.launch(), origin, point);
    }

    @GameTest(template = ARENA, batch = "auto_lock_laser", skyAccess = true)
    public static void autoLockLaserTracksAndFires(GameTestHelper test) {
        var level = test.getLevel();
        var point = test.absolutePos(new BlockPos(35,16,35)).getCenter();
        var zombie = mob(test, EntityType.HUSK, point.add(2,0,0));
        var warden = mob(test, EntityType.WARDEN, point.add(-9,0,0));
        var marker = new StratagemMarkerEntity(ModEntityTypes.STRATAGEM_MARKER.get(), level);
        marker.configure(CBCStratagems.id("orbital_railcannon_strike"), null, point, 0);
        var saved = marker.saveWithoutId(new CompoundTag());
        saved.putInt("elapsed_ticks", railLaunchTick(test, point) - 4);
        marker.load(saved);
        marker.tick();
        test.assertTrue(marker.totalCountdownTicks()==20 && marker.isAutoLockActive() && marker.lockedEntityId()==warden.getId(), "heavy hostile acquired");
        Vec3 origin = marker.lockOrigin();
        Vec3 center = warden.getBoundingBox().getCenter();
        Vec3 expected = new Vec3(center.x, Math.min(level.getMaxBuildHeight() - 1, center.y + 256), center.z - 42);
        test.assertTrue(origin != null && origin.distanceToSqr(expected) < 1e-12,
                "angled launch point during countdown: " + origin);
        var copy = new StratagemMarkerEntity(ModEntityTypes.STRATAGEM_MARKER.get(), level);
        copy.getEntityData().assignValues(marker.getEntityData().getNonDefaultValues());
        test.assertTrue(origin.equals(copy.lockOrigin()), "tracking client receives all origin coordinates");
        warden.moveTo(point.add(36,0,0));
        marker.tick();
        test.assertTrue(marker.lockedEntityId()==warden.getId(), "retention band");
        warden.moveTo(point.add(42,0,0));
        marker.tick();
        test.assertTrue(marker.lockedEntityId()==zombie.getId(), "reacquired inside search radius");
        var restored = new StratagemMarkerEntity(ModEntityTypes.STRATAGEM_MARKER.get(), level);
        restored.load(marker.saveWithoutId(new CompoundTag()));
        marker = restored;
        test.assertTrue(origin.equals(marker.lockOrigin()), "origin survives countdown reload");
        warden.moveTo(point.add(8,0,6));
        marker.tick();
        test.assertTrue(marker.getBoundingBoxForCulling().contains(warden.getEyePosition()) && marker.lockedEntityId()==warden.getId(), "moving heavy reacquired");
        warden.moveTo(point.add(10,0,8));
        marker.tick();
        var aim = warden.getBoundingBox().getCenter();
        test.assertTrue(marker.lockShot() == -1 && marker.lockStarted() == -1 && marker.isAutoLockActive()
                && marker.lockedEntity() == warden, "launch stops lock audio and keeps the target");
        var shots = level.getEntitiesOfClass(StrikeShellProjectile.class, new AABB(origin, origin).inflate(1));
        test.assertTrue(shots.size() == 1 && origin.equals(shots.getFirst().position()), "shot starts at the synced origin");
        test.assertTrue(shots.getFirst().getDeltaMovement().normalize().distanceToSqr(aim.subtract(origin).normalize()) < 1e-12,
                "shot travels along final live laser vector");
        for (int i=0; i<7 && warden.isAlive(); i++) shots.getFirst().tick();
        test.assertTrue(!warden.isAlive() && zombie.isAlive(), "tracked shot struck moved target");
        marker.tick();
        test.assertTrue(marker.lockedEntity() == null && marker.isAutoLockActive() && origin.equals(marker.lockOrigin()),
                "target death keeps the marker-to-origin laser");
        test.succeed();
    }

    @GameTest(template = ARENA, batch = "railcannon_lifetime", skyAccess = true)
    public static void railcannonLockLifetime(GameTestHelper test) {
        var level = test.getLevel();
        // The lock requires a loaded, unobstructed 42-block approach at the very first tick.
        var anchor = test.absolutePos(new BlockPos(35, 16, 35));
        int highest = anchor.getY();
        for (int z = -43; z <= 0; z++) {
            for (int x = 0; x <= 3; x++) {
                var pos = anchor.offset(x, 0, z);
                int ground = level.getChunk(pos).getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE,
                        pos.getX() & 15, pos.getZ() & 15);
                highest = Math.max(highest, ground + 2);
            }
        }
        var point = anchor.atY(highest).getCenter();
        var target = mob(test, EntityType.HUSK, point.add(3, 0, 0));
        var marker = new StratagemMarkerEntity(ModEntityTypes.STRATAGEM_MARKER.get(), level);
        marker.configure(CBCStratagems.id("orbital_railcannon_strike"), null, point, 0);
        test.assertTrue(marker.isAutoLockActive(), "spawn metadata selects the laser before acquisition");
        int launchTick = railLaunchTick(test, point);
        Vec3 origin = null;
        for (int tick = 0; tick <= 40; tick++) {
            if (tick == 39) target.kill();
            marker.tick();
            if (tick == 0) origin = marker.lockOrigin();
            test.assertTrue(origin != null && origin.equals(marker.lockOrigin()) && marker.isAutoLockActive(),
                    "laser at tick " + tick);
            test.assertTrue(marker.isRemoved() == (tick == 40), "discard at impact, tick " + tick);
            test.assertTrue(marker.remainingTicks() == Math.max(20 - tick, 0), "countdown at " + tick);
            test.assertTrue(marker.arrivalTicks() == (tick >= 20 && tick < 40 ? tick - 19 : 0), "arrival at " + tick);
            test.assertTrue(tick < launchTick ? marker.lockShot() == 0 && marker.lockStarted() >= 0
                    : marker.lockShot() == -1 && marker.lockStarted() == -1, "lock audio at tick " + tick);
            if (tick >= launchTick && tick < 40) {
                test.assertTrue(marker.lockedEntity() == (tick == 39 ? null : target), "flight target at " + tick);
                var saved = marker.saveWithoutId(new CompoundTag());
                for (boolean legacy : List.of(false, true)) {
                    if (legacy) {
                        saved.remove("auto_lock_active");
                        saved.remove("lock_target");
                    }
                    var copy = new StratagemMarkerEntity(ModEntityTypes.STRATAGEM_MARKER.get(), level);
                    copy.load(saved);
                    test.assertTrue(copy.lockedEntity() == (!legacy && tick < 39 ? target : null),
                            "restore a live target by UUID when available");
                    for (int t = tick; t <= 40; t++) {
                        test.assertTrue(copy.isAutoLockActive() && origin.equals(copy.lockOrigin())
                                && copy.lockShot() == -1 && copy.lockStarted() == -1 && copy.isRemoved() == (t == 40),
                                "flight reload at " + tick + ", resumed tick " + t + ", legacy=" + legacy);
                        if (t < 40) copy.tick();
                    }
                }
            }
        }
        test.succeed();
    }

    @GameTest(template = ARENA, batch = "lock_transitions", skyAccess = true)
    public static void autoLockVolleyTransitions(GameTestHelper test) {
        var level = test.getLevel();
        var point = test.absolutePos(new BlockPos(35, 16, 35)).getCenter();
        var target = mob(test, EntityType.HUSK, point.add(3, 0, 0));
        var id = CBCStratagems.id("orbital_railcannon_strike");
        var rail = StratagemRegistry.get(id).orElseThrow().firePlan().volleys().getFirst();
        int launchTick = railLaunchTick(test, point);
        for (boolean pointTail : List.of(false, true)) {
            var volley = rail.withTiming(0, 2, 8, 1, 0);
            var pointShot = new StratagemFireEntry(rail.projectileStack(), 16, 1, 0, 1, 0,
                    StratagemTargetingSpec.DEFAULT, rail.trajectory(), rail.launch());
            var plan = new StratagemFirePlan(pointTail ? List.of(volley, pointShot) : List.of(volley));
            var marker = new StratagemMarkerEntity(ModEntityTypes.STRATAGEM_MARKER.get(), level);
            marker.configure(id, null, point, 0);
            var saved = marker.saveWithoutId(new CompoundTag());
            saved.put("fire_plan_snapshot", StratagemFirePlan.CODEC.encodeStart(NbtOps.INSTANCE, plan).getOrThrow());
            marker.load(saved);
            for (int tick = 0; tick <= (pointTail ? 56 : 48); tick++) {
                marker.tick();
                boolean laser = !pointTail || tick < launchTick + 8;
                test.assertTrue(marker.isAutoLockActive() == laser && (!laser || marker.lockOrigin() != null),
                        "beam mode at tick " + tick + ", pointTail=" + pointTail);
                test.assertTrue(marker.lockedEntity() == (laser ? target : null), "beam endpoint at " + tick);
                int shot = tick < launchTick ? 0 : tick > launchTick && tick < launchTick + 8 ? 1 : -1;
                test.assertTrue(marker.lockShot() == shot && (shot < 0 ? marker.lockStarted() == -1 : marker.lockStarted() >= 0),
                        "per-shot lock audio at " + tick);
                test.assertTrue(marker.isRemoved() == (tick == (pointTail ? 56 : 48)), "impact at " + tick);
            }
        }
        test.succeed();
    }
}
