package com.aeroseira.cbcstratagems.destruction;

import com.aeroseira.cbcstratagems.registry.ModConfigs;
import com.aeroseira.cbcstratagems.stratagem.StrikeImpactVfxPreset;
import java.util.ArrayList;
import java.util.List;
import java.util.SplittableRandom;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.level.Explosion;
import net.minecraft.util.Mth;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("minecraft")
@PrefixGameTestTemplate(false)
public class BlastTuningGameTests {
    private static final String ARENA = "cbc_stratagems/destruction_arena";
    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
    private static final double[] POWERS = {.25, 1, 4};

    @GameTest(template = ARENA, skyAccess = true, batch = "conventional_fluids")
    public static void shallowFluidsExposeTheBed(GameTestHelper test) {
        var level = test.getLevel();
        var bed = test.absolutePos(new BlockPos(55, 41, 36));
        for (var preset : List.of(StrikeImpactVfxPreset.HEAVY, StrikeImpactVfxPreset.SUPER_HEAVY)) {
            for (var fluid : List.of(Blocks.WATER, Blocks.LAVA)) {
                for (int depth = 1; depth <= 3; depth++) {
                    fill(level, bed.offset(-5, 1, -5), bed.offset(5, 4, 5), Blocks.AIR);
                    fill(level, bed.offset(-5, -2, -5), bed.offset(0, 0, 5), Blocks.STONE);
                    fill(level, bed.offset(1, -2, -5), bed.offset(5, 0, 5), Blocks.DIRT);
                    fill(level, bed.offset(-5, 1, -5), bed.offset(5, depth, 5), fluid);
                    var blast = new ConventionalDestruction(level, bed.above(depth + 1).getCenter(), preset, null, null);
                    try {
                        blast.impact();
                        test.assertTrue(level.isEmptyBlock(bed.above()) && level.isEmptyBlock(bed)
                                && level.isEmptyBlock(bed.east()), preset + " failed through " + depth + " " + fluid);
                    } finally {
                        blast.close();
                    }
                }
            }
        }
        // At the lowest shield threshold vanilla water has exactly the threshold resistance.
        // Exercise the host material even for a waterlogged block with an empty collision shape.
        var threshold = ModConfigs.SHIELD_RESISTANCE_THRESHOLD;
        double previous = threshold.get();
        try {
            threshold.set(100.0);
            var wet = net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED;
            level.setBlock(bed, Blocks.OAK_SLAB.defaultBlockState().setValue(wet, true), FLAGS);
            level.setBlock(bed.east(), Blocks.BARRIER.defaultBlockState().setValue(wet, true), FLAGS);
            level.setBlock(bed.west(), Blocks.SEAGRASS.defaultBlockState(), FLAGS);
            var blast = new ConventionalDestruction(level, bed.above().getCenter(), StrikeImpactVfxPreset.HEAVY, null, null);
            try {
                blast.impact();
                test.assertTrue(level.isEmptyBlock(bed) && level.isEmptyBlock(bed.west())
                        && level.getBlockState(bed.east()).is(Blocks.BARRIER), "waterlogged hosts retain their resistance");
            } finally {
                blast.close();
            }
        } finally {
            threshold.set(previous);
        }
        test.succeed();
    }

    @GameTest(template = ARENA, skyAccess = true, batch = "strike_damage_peaks")
    public static void conventionalWardenAndLiveDamage(GameTestHelper test) {
        var level = test.getLevel();
        var p = test.absolutePos(new BlockPos(55, 45, 36));
        for (var preset : List.of(StrikeImpactVfxPreset.HEAVY, StrikeImpactVfxPreset.SUPER_HEAVY)) {
            var warden = EntityType.WARDEN.create(level);
            warden.moveTo(p.getCenter());
            level.addFreshEntity(warden);
            var center = warden.getBoundingBox().getCenter().add(preset == StrikeImpactVfxPreset.HEAVY ? 1.5 : 6, 0, 0);
            var blast = new ConventionalDestruction(level, center, preset, null, null);
            try {
                test.assertTrue(warden.getHealth() == 500, "full health Warden");
                blast.impact();
                test.assertTrue(warden.isDeadOrDying(), preset + " kills Warden on first damage");
            } finally {
                blast.close();
                warden.discard();
            }
        }
        var target = new DamageRecordingCow(level, p);
        var blast = new ConventionalDestruction(level, target.getBoundingBox().getCenter(),
                StrikeImpactVfxPreset.HEAVY, null, null);
        var bonus = ModConfigs.HEAVY_DAMAGE.coreBonus();
        double previous = bonus.get();
        try {
            bonus.set(150.0);
            blast.impact();
            test.assertTrue(Math.abs(target.received - 210) < .01, "live core bonus " + target.received);
        } finally {
            bonus.set(previous);
            target.discard();
            blast.close();
        }
        test.succeed();
    }

    @GameTest(template = ARENA, skyAccess = true, batch = "nuclear_flash_peaks")
    public static void nuclearFlashPeaksAndLiveConfig(GameTestHelper test) {
        var level = test.getLevel();
        // Give every excavation a fresh, exposed pad above the shared test terrain.
        var p = test.absolutePos(new BlockPos(55, 0, 36)).atY(level.getMaxBuildHeight() - 16);
        for (var preset : List.of(StrikeImpactVfxPreset.FISSION, StrikeImpactVfxPreset.FUSION)) {
            var settings = preset == StrikeImpactVfxPreset.FUSION ? ModConfigs.FUSION_DAMAGE : ModConfigs.FISSION_DAMAGE;
            var bonus = settings.flash().coreBonus();
            double original = bonus.get();
            try {
                for (boolean edited : List.of(false, true)) {
                    fill(level, p.offset(-2, -3, -2), p.offset(2, -1, 2), Blocks.STONE);
                    var target = new DamageRecordingCow(level, p);
                    // The probe passes 1/1000 of each damage reading through vanilla hurt().
                    // A fusion flash alone exceeds a cow's default health before ground contact.
                    target.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH).setBaseValue(40);
                    target.setHealth(target.getMaxHealth());
                    var blast = new NuclearDestruction(level, target.getBoundingBox().getCenter(), preset, null, null,
                            level.getGameTime() - 500, 721, .5);
                    try {
                        if (edited) bonus.set(127.0);
                        double expected = edited ? settings.flash().baseDamage().get() + 127
                                : preset == StrikeImpactVfxPreset.FUSION ? 12000 : 5020;
                        blast.impact(0);
                        test.assertTrue(Math.abs(target.flash - expected) < .01,
                                preset + " flash " + target.flash + " expected " + expected);
                        double mach = preset == StrikeImpactVfxPreset.FUSION ? 1600 : 800;
                        double contact = preset == StrikeImpactVfxPreset.FUSION ? 2400 : 1200;
                        test.assertTrue(Math.abs(target.shock - mach) < .01, preset + " Mach peak " + target.shock);
                        test.assertTrue(target.isAlive(), "damage witness survived the flash and Mach front");
                        while (blast.coreReady()) blast.carve(256, 2048);
                        test.assertTrue(Math.abs(target.shock - mach - contact) < .01,
                                preset + " sustained peak " + (target.shock - mach));
                    } finally {
                        blast.close();
                        target.discard();
                    }
                }
            } finally {
                bonus.set(original);
            }
        }
        test.succeed();
    }

    @GameTest(template = ARENA, skyAccess = true, batch = "conventional_power")
    public static void conventionalPower(GameTestHelper test) {
        var level = test.getLevel();
        var p = test.absolutePos(new BlockPos(55, 41, 36));
        int[] depth = new int[3], wall = new int[3];
        double[] damage = new double[3], impulse = new double[3];
        double previous = ModConfigs.destructionPowerMultiplier();
        for (int i = 0; i < POWERS.length; i++) {
            fill(level, p.offset(-12, -26, -12), p.offset(24, 0, 12), Blocks.STONE);
            fill(level, p.offset(4, 1, -3), p.offset(23, 6, 3), Blocks.STONE_BRICKS);
            var target = new DamageRecordingCow(level, p.west(8).above());
            ConventionalDestruction blast;
            try {
                ModConfigs.DESTRUCTION_POWER_MULTIPLIER.set(POWERS[i]);
                blast = new ConventionalDestruction(level, Vec3.atCenterOf(p.above()),
                        StrikeImpactVfxPreset.SUPER_HEAVY, null, null);
            } finally {
                ModConfigs.DESTRUCTION_POWER_MULTIPLIER.set(previous);
            }
            try {
                blast.impact();
                while (depth[i] <= 26 && level.isEmptyBlock(p.below(depth[i]))) depth[i]++;
                for (int x = 4; x <= 23; x++) if (level.isEmptyBlock(p.offset(x, 2, 0))) wall[i]++;
                damage[i] = target.received;
                impulse[i] = target.getDeltaMovement().length();
            } finally {
                target.discard();
                blast.close();
            }
        }
        increasing(test, "conventional center depth", depth[0], depth[1], depth[2]);
        increasing(test, "excavated wall thickness", wall[0], wall[1], wall[2]);
        increasing(test, "conventional damage", damage);
        increasing(test, "conventional impulse", impulse);
        test.succeed();
    }

    @GameTest(template = ARENA, skyAccess = true, batch = "nuclear_power_cuts")
    public static void nuclearPowerCutsAndTransmission(GameTestHelper test) {
        var level = test.getLevel();
        var p = test.absolutePos(new BlockPos(55, 84, 36));
        int[] depth = new int[3], wall = new int[3];
        for (int i = 0; i < POWERS.length; i++) {
            fill(level, p.offset(-17, -74, -17), p.offset(17, 0, 17), Blocks.STONE);
            fill(level, p.offset(1, 1, 0), p.offset(16, 1, 0), Blocks.END_STONE);
            set(level, p.offset(18, 1, 0), Blocks.OAK_PLANKS);
            set(level, p.offset(-6, 1, 0), Blocks.ENDER_CHEST);
            set(level, p.offset(-10, 1, 0), Blocks.OAK_PLANKS);
            set(level, p.offset(0, 1, -3), Blocks.BEDROCK);
            set(level, p.offset(0, 1, -8), Blocks.OAK_PLANKS);
            fill(level, p.offset(17, -2, 3), p.offset(84, 0, 5), Blocks.STONE);
            // A separated roof at the outer structural resistance threshold.
            fill(level, p.offset(1, 3, 4), p.offset(82, 3, 4), Blocks.END_STONE);
            var armor = net.minecraft.core.registries.BuiltInRegistries.BLOCK.get(ContextualShieldGameTests.ARMORED_MASONRY);
            for (int x = 33; x <= 45; x += 2) set(level, p.offset(x, 3, 4), armor);
            var blast = nuclear(level, p, POWERS[i], level.getGameTime() - 500);
            try {
                blast.impact(4096);
                while (blast.coreReady()) blast.carve(128, 1024);
                while (depth[i] <= 74 && level.isEmptyBlock(p.below(depth[i]))) depth[i]++;
                for (int x = 1; x <= 82; x++) if (level.isEmptyBlock(p.offset(x, 3, 4))) wall[i]++;
                test.assertTrue(level.isEmptyBlock(p.offset(18, 1, 0)),
                        "transmission through sixteen end-stone blocks at " + POWERS[i]);
                test.assertTrue(level.isEmptyBlock(p.offset(-10, 1, 0)),
                        "transmission through an intact ender chest at " + POWERS[i]);
                test.assertTrue(level.isEmptyBlock(p.offset(0, 1, -8))
                                && level.getBlockState(p.offset(0, 1, -3)).is(Blocks.BEDROCK),
                        "core cleared behind hard panel at " + POWERS[i]);
            } finally {
                blast.close();
            }
        }
        increasing(test, "nuclear center depth", depth[0], depth[1], depth[2]);
        increasing(test, "structural resistance reach", wall[0], wall[1], wall[2]);
        test.succeed();
    }

    @GameTest(template = ARENA, skyAccess = true, batch = "nuclear_power_entities", timeoutTicks = 100)
    public static void nuclearPowerAcrossEntityFronts(GameTestHelper test) {
        var level = test.getLevel();
        var p = test.absolutePos(new BlockPos(55, 44, 36));
        double[] heat = new double[3], mach = new double[3], contact = new double[3];
        double[] machPush = new double[3], contactPush = new double[3];
        var blast = new NuclearDestruction[3];
        for (int i = 0; i < POWERS.length; i++) {
            int index = i;
            test.runAfterDelay(1 + 25 * i, () -> {
                fill(level, p.offset(-16, -10, -16), p.offset(16, 0, 16), Blocks.STONE);
                var target = new DamageRecordingCow(level, p.east(7).above());
                blast[index] = nuclear(level, p, POWERS[index], level.getGameTime());
                blast[index].impact(4096);
                heat[index] = target.received;
                target.discard();
            });
            test.runAfterDelay(18 + 25 * i, () -> {
                try {
                    var target = new DamageRecordingCow(level, p.east(7).above());
                    blast[index].clock(4096);
                    mach[index] = target.received;
                    machPush[index] = target.getDeltaMovement().x;
                    target.discard();
                    var late = new DamageRecordingCow(level, p.east(7).above());
                    while (blast[index].coreReady()) blast[index].carve(128, 1024);
                    contact[index] = late.received;
                    contactPush[index] = late.getDeltaMovement().x;
                    late.discard();
                } finally {
                    blast[index].close();
                }
                if (index == 2) {
                    for (var series : List.of(heat, mach, contact, machPush, contactPush)) {
                        increasing(test, "nuclear damage or impulse", series);
                        test.assertTrue(Math.abs(series[2] / series[1] - 4) < .01
                                && Math.abs(series[0] / series[1] - .25) < .01, "power ratios at the same position " + java.util.Arrays.toString(series));
                    }
                    test.succeed();
                }
            });
        }
    }

    @GameTest(template = ARENA, skyAccess = true, batch = "entity_cover_modes")
    public static void coverModesAcrossAllDamageFronts(GameTestHelper test) {
        var level = test.getLevel();
        var p = test.absolutePos(new BlockPos(56, 36, 36));
        var center = Vec3.atCenterOf(p.above());
        boolean original = ModConfigs.ENTITY_DAMAGE_SHIELDING.get();
        test.assertTrue(!original, "entity damage shielding defaults off");
        var strikes = new NuclearDestruction[2];
        for (int i = 0; i < 2; i++) {
            int index = i;
            boolean shielded = i == 1;
            test.runAfterDelay(1 + i * 22, () -> {
                fill(level, p.offset(-14, -14, -12), p.offset(14, 0, 12), Blocks.STONE);
                fill(level, p.offset(4, -10, -8), p.offset(4, 8, 8), Blocks.BEDROCK);
                var open = new DamageRecordingCow(level, p.west(9).above());
                var behind = new DamageRecordingCow(level, p.east(9).above());
                try {
                    ModConfigs.ENTITY_DAMAGE_SHIELDING.set(shielded);
                    var shell = new ConventionalDestruction(level, center, StrikeImpactVfxPreset.HEAVY, null, null);
                    try {
                        shell.impact();
                        equalRatio(test, "conventional damage", open.received,
                                behind.received, shielded ? .3 : 1);
                        equalRatio(test, "conventional impulse", open.getDeltaMovement().length(),
                                behind.getDeltaMovement().length(), shielded ? .3 : 1);
                    } finally {
                        shell.close();
                    }
                    strikes[index] = new NuclearDestruction(level, center, StrikeImpactVfxPreset.FISSION, null, null,
                            level.getGameTime(), 721, .5);
                } finally {
                    ModConfigs.ENTITY_DAMAGE_SHIELDING.set(original);
                    open.discard();
                    behind.discard();
                }
                fill(level, p.offset(-14, -14, -12), p.offset(14, 0, 12), Blocks.STONE);
                fill(level, p.offset(4, -10, -8), p.offset(4, 8, 8), Blocks.BEDROCK);
                open = new DamageRecordingCow(level, p.west(9).above());
                behind = new DamageRecordingCow(level, p.east(9).above());
                strikes[index].impact(4096);
                equalRatio(test, "prompt flash", open.received,
                        behind.received, shielded ? 0 : 1);
                open.discard();
                behind.discard();
            });
            test.runAfterDelay(18 + i * 22, () -> {
                var blast = strikes[index];
                try {
                    var open = new DamageRecordingCow(level, p.west(9).above());
                    var behind = new DamageRecordingCow(level, p.east(9).above());
                    blast.clock(4096);
                    equalRatio(test, "Mach damage", open.received,
                            behind.received, shielded ? .3 : 1);
                    equalRatio(test, "Mach impulse", open.getDeltaMovement().length(),
                            behind.getDeltaMovement().length(), shielded ? .3 : 1);
                    open.discard();
                    behind.discard();
                    open = new DamageRecordingCow(level, p.west(9).above());
                    behind = new DamageRecordingCow(level, p.east(9).above());
                    while (blast.coreReady()) blast.carve(256, 2048);
                    equalRatio(test, "sustained damage", open.received,
                            behind.received, shielded ? 0 : 1);
                    equalRatio(test, "sustained impulse", open.getDeltaMovement().length(),
                            behind.getDeltaMovement().length(), shielded ? 0 : 1);
                    open.discard();
                    behind.discard();
                } finally {
                    blast.close();
                }
                if (shielded) test.succeed();
            });
        }
    }

    private static void equalRatio(GameTestHelper test, String front, double open, double covered, double expected) {
        test.assertTrue(open > 0 && Math.abs(covered / open - expected) < .001,
                front + " behind wall " + covered + ", open " + open + ", expected ratio " + expected);
    }

    private static NuclearDestruction nuclear(ServerLevel level, BlockPos ground, double power, long emission) {
        double previous = ModConfigs.destructionPowerMultiplier();
        try {
            ModConfigs.DESTRUCTION_POWER_MULTIPLIER.set(power);
            return new NuclearDestruction(level, Vec3.atCenterOf(ground.above()), StrikeImpactVfxPreset.FISSION,
                    null, null, emission, 721, .5);
        } finally {
            ModConfigs.DESTRUCTION_POWER_MULTIPLIER.set(previous);
        }
    }

    private static void increasing(GameTestHelper test, String name, double... values) {
        test.assertTrue(values[0] >= 0 && values[0] < values[1] && values[1] < values[2],
                name + " at 0.25/1/4: " + java.util.Arrays.toString(values));
    }

    @GameTest(template = ARENA, skyAccess = true, batch = "forest_fission")
    public static void fissionForest(GameTestHelper test) { forest(test, StrikeImpactVfxPreset.FISSION); }

    @GameTest(template = ARENA, skyAccess = true, batch = "forest_fusion")
    public static void fusionForest(GameTestHelper test) { forest(test, StrikeImpactVfxPreset.FUSION); }

    @GameTest(template = ARENA, skyAccess = true, batch = "forest_500kg")
    public static void conventionalForest(GameTestHelper test) { forest(test, StrikeImpactVfxPreset.SUPER_HEAVY); }

    private static void forest(GameTestHelper test, StrikeImpactVfxPreset preset) {
        var level = test.getLevel();
        var p = test.absolutePos(new BlockPos(55, 15, 36));
        var center = Vec3.atCenterOf(p);
        var conventional = preset.nuclear() ? null : new ConventionalDestruction(level, center, preset, null, null);
        var nuclear = preset.nuclear() ? new NuclearDestruction(level, center, preset, null, null,
                level.getGameTime() - 500, 721, .25) : null;
        int distance = preset.nuclear() ? (int) (.17 * preset.ring) : (int) (1.08 * conventional.radius);
        int top = 62;
        var exposed = new ArrayList<BlockPos>();
        var protectedLeaves = new ArrayList<BlockPos>();
        var atIgnition = Blocks.OAK_LEAVES.defaultBlockState().setValue(LeavesBlock.DISTANCE, 2);
        for (int sign : new int[]{-1, 1}) {
            for (int x = distance - 2; x <= distance + 2; x++) {
                for (int z = -3; z <= 3; z++) {
                    var base = p.offset(sign * x, 0, z);
                    if ((x + z) % 3 == 0) fill(level, base, base.above(3), Blocks.OAK_LOG);
                    for (int y = 4; y <= top; y++) {
                        if (y == 8 || y == 9) continue; // Separate lower and upper crowns.
                        var q = base.above(y);
                        level.setBlock(q, atIgnition, FLAGS);
                        (sign == 1 ? exposed : protectedLeaves).add(q);
                    }
                }
            }
        }
        for (int z = -6; z <= 6; z++) {
            var wall = p.offset(-7, -2, z);
            fill(level, wall, wall.above(top + 3), Blocks.BEDROCK);
        }
        // A single tall trunk is cut at its foot, with its entire crown above the geometric cap.
        var tall = p.offset(4, 0, 4);
        fill(level, tall, tall.above(top - 4), Blocks.SPRUCE_LOG);
        for (int y = top - 3; y <= top; y++) level.setBlock(tall.above(y), atIgnition, FLAGS);
        var replaced = p.offset(distance, top, 0);
        var detached = p.offset(distance, top + 3, 0);
        level.setBlock(detached, atIgnition, FLAGS);
        try {
            if (preset.nuclear()) nuclear.impact(4096);
            else conventional.impact();
            // Reproduce the scheduled vanilla distance update before deferred terrain work runs.
            for (var q : exposed) {
                if (level.getBlockState(q).is(Blocks.OAK_LEAVES))
                    level.setBlock(q, atIgnition.setValue(LeavesBlock.DISTANCE, 7), FLAGS);
            }
            level.setBlock(replaced, Blocks.BIRCH_LEAVES.defaultBlockState(), FLAGS);
            if (preset.nuclear()) {
                // Verify the sustained front independently of the flash and Mach terrain lanes.
                while (nuclear.coreReady()) nuclear.carve(17, 83);
            } else {
                while (!conventional.finished()) conventional.advance(17, 83);
            }
            test.assertTrue(level.isEmptyBlock(tall) && level.isEmptyBlock(tall.above(top)),
                    "crown above a felled tall trunk");
            for (var q : exposed) if (!q.equals(replaced))
                test.assertTrue(level.isEmptyBlock(q), preset + " exposed crown at " + q.subtract(p));
            if (preset.nuclear()) while (!nuclear.finished()) nuclear.advance(17, 83);
            test.assertTrue(level.getBlockState(replaced).is(Blocks.BIRCH_LEAVES)
                    && level.getBlockState(detached).is(Blocks.OAK_LEAVES), "replacement and disconnected high leaves");
            for (var q : protectedLeaves)
                test.assertTrue(level.getBlockState(q).is(Blocks.OAK_LEAVES), "shielded canopy at " + q.subtract(p));
            test.assertTrue(level.getBlockState(p.offset(-distance, 1, -Math.floorMod(distance, 3))).is(Blocks.OAK_LOG),
                    "shielded trunk");
        } finally {
            if (nuclear != null) nuclear.close();
            else conventional.close();
        }
        test.succeed();
    }

    @GameTest(template = ARENA, skyAccess = true, batch = "forest_fringe")
    public static void outerMachAndConventionalCrownContinuity(GameTestHelper test) {
        var level = test.getLevel();
        var origin = test.absolutePos(new BlockPos(55, 16, 36));
        for (boolean mach : new boolean[]{true, false}) {
            double radius = mach ? 40 : 32, outer = mach ? radius : 1.25 * radius;
            var center = Vec3.atCenterOf(origin);
            var context = new Explosion(level, null, center.x, center.y, center.z, (float) radius,
                    false, Explosion.BlockInteraction.DESTROY);
            var blocks = new BlastBlocks(level, context, new SplittableRandom(123), 0, 0);
            var selected = origin.east((int) (mach ? .83 * outer : radius + .82 * (outer - radius)));
            var lower = new ArrayList<BlockPos>();
            var leaf = Blocks.OAK_LEAVES.defaultBlockState().setValue(LeavesBlock.DISTANCE, 2);
            for (int dx = -3; dx <= 3; dx++) for (int dz = -11; dz <= 11; dz++) {
                var base = selected.offset(dx, 1, dz);
                lower.add(base);
                for (int y = 0; y < 40; y++) level.setBlock(base.above(y), leaf, FLAGS);
            }
            var gap = selected.above(33);
            set(level, gap, Blocks.AIR);
            long seed = Mth.getSeed(selected.getX() >> 2, 0, selected.getZ() >> 2);
            try (var view = new IgnitionTerrain(blocks, center, outer); var drops = blocks.limitDrops()) {
                for (var base : lower) level.setBlock(base.above(38), leaf.setValue(LeavesBlock.DISTANCE, 7), FLAGS);
                var wind = mach ? new NuclearMachWave(view, center, radius, seed) : null;
                var shell = mach ? null : new SurfaceWave(new CanopySweep(view), center, radius, outer, radius, outer, seed);
                while (mach ? wind.ready(outer) : !shell.finished()) {
                    var work = mach ? wind.advance(outer, 3, 19) : shell.advance(3, 19);
                    test.assertTrue(work.edits() <= 3 && work.probes() <= 19, "canopy exceeded shell budget");
                }
            }
            int removed = 0;
            for (var base : lower) {
                if (base.equals(selected.above())) continue;
                boolean hit = level.isEmptyBlock(base);
                if (hit) removed++;
                for (int y = 1; y < 40; y++)
                    test.assertTrue(level.isEmptyBlock(base.above(y)) == hit, "partial fringe crown at " + base);
            }
            test.assertTrue(removed > 0 && removed < lower.size() - 1, "fringe contains hit and intact columns");
            test.assertTrue(level.isEmptyBlock(selected.above(32))
                    && level.getBlockState(gap.above()).is(Blocks.OAK_LEAVES), "original gap stops upward sweep");
            for (var base : lower) fill(level, base, base.above(39), Blocks.AIR);
        }
        test.succeed();
    }

    private static void set(ServerLevel level, BlockPos pos, Block block) {
        level.setBlock(pos, block.defaultBlockState(), FLAGS);
    }

    private static void fill(ServerLevel level, BlockPos from, BlockPos to, Block block) {
        for (var q : BlockPos.betweenClosed(from, to)) set(level, q, block);
    }
}
