package com.aeroseira.cbcstratagems.destruction;

import com.aeroseira.cbcstratagems.CBCStratagems;
import com.aeroseira.cbcstratagems.network.BlastSurfacePacket;
import com.aeroseira.cbcstratagems.network.BlastArrivalPacket;
import com.aeroseira.cbcstratagems.network.ClientboundStratagemImpactFxPacket;
import com.aeroseira.cbcstratagems.registry.ModConfigs;
import com.aeroseira.cbcstratagems.registry.ModPackets;
import com.aeroseira.cbcstratagems.stratagem.StrikeGroundContact;
import com.aeroseira.cbcstratagems.stratagem.StrikeImpactVfxPreset;
import com.aeroseira.cbcstratagems.stratagem.StrikeWaveMath;
import io.netty.buffer.Unpooled;
import java.util.ArrayList;
import java.util.List;
import java.util.SplittableRandom;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.Cow;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.network.connection.ConnectionType;

@GameTestHolder("minecraft")
@PrefixGameTestTemplate(false)
public class NuclearDestructionGameTests {
    private static final String ARENA = "cbc_stratagems/destruction_arena";
    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
    private static final StrikeImpactVfxPreset FISSION = StrikeImpactVfxPreset.FISSION,
            FUSION = StrikeImpactVfxPreset.FUSION;

    @GameTest(template = ARENA, skyAccess = true, batch = "nuclear_flash")
    public static void intactThermalShadow(GameTestHelper test) {
        var level = test.getLevel();
        var anchor = test.absolutePos(new BlockPos(58, 18, 36));
        // Nearby batches may leave a roof above the nominal fixture. Both lanes need open sky.
        int terrain = StrikeDestructionGameTests.highestSurface(level, anchor.offset(-23, 0, -4), anchor.offset(23, 0, 4));
        var base = new BlockPos(anchor.getX(), Math.max(anchor.getY(), terrain + 1), anchor.getZ());
        fill(level, base.offset(-23, 0, -2), base.offset(23, 0, 2), Blocks.STONE);
        fill(level, base.offset(3, 1, -4), base.offset(5, 5, 4), Blocks.STONE);
        set(level, base.west(16).above().north(), Blocks.OAK_PLANKS);
        set(level, base.east(16).above().north(), Blocks.OAK_PLANKS);
        var open = cow(level, base.west(21).above());
        var covered = cow(level, base.east(21).above());
        for (var p : List.of(base.west(20).above(), base.east(20).above())) {
            set(level, p, Blocks.SNOW);
            leaves(level, p.south());
        }
        var center = Vec3.atCenterOf(base).add(0, .3, 0);
        NuclearDestruction blast;
        var previousSetting = ModConfigs.ENTITY_DAMAGE_SHIELDING.get();
        try {
            ModConfigs.ENTITY_DAMAGE_SHIELDING.set(true);
            blast = new NuclearDestruction(level, center, FISSION, null, null, level.getGameTime(), 81, 1);
        } finally {
            ModConfigs.ENTITY_DAMAGE_SHIELDING.set(previousSetting);
        }
        blast.impact(ModConfigs.destructionMaxBlocksPerTick());
        test.assertTrue(
                open.getHealth() < 200 && open.isOnFire() && !open.hasEffect(MobEffects.BLINDNESS),
                "exposed to prompt flash");
        test.assertTrue(
                covered.getHealth() == 200 && !covered.isOnFire() && !covered.hasEffect(MobEffects.BLINDNESS),
                "pre-carve thermal shadow");
        var fireTick = level.getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_DOFIRETICK);
        boolean originalFireTick = fireTick.get();
        try {
            fireTick.set(true, level.getServer());
            while (blast.ready(0)) blast.advance(64, 512);
        } finally {
            fireTick.set(originalFireTick, level.getServer());
        }
        test.assertTrue(
                level.isEmptyBlock(base.west(20).above())
                        && level.isEmptyBlock(base.west(20).above().south()),
                "exposed snow and foliage evaporated");
        test.assertTrue(
                level.getBlockState(base.east(20).above()).is(Blocks.SNOW)
                        && level.getBlockState(base.east(20).above().south()).is(Blocks.OAK_LEAVES),
                "shielded snow and foliage intact");
        test.assertTrue(level.getBlockState(base.west(16).above(2).north()).is(Blocks.FIRE)
                        && level.isEmptyBlock(base.east(16).above(2).north()), "flash ignites only exposed fuel");
        blast.close();
        test.succeed();
    }

    @GameTest(template = ARENA, skyAccess = true, batch = "weak_band_soil")
    public static void weakBandScoursOnlyExposedSoftSoil(GameTestHelper test) {
        var level = test.getLevel();
        var bed = test.absolutePos(new BlockPos(54, 35, 36));
        var center = Vec3.atBottomCenterOf(bed.above());
        // Half-size fission has a 47.58-block strong radius and a 55.72-block soil radius.
        fill(level, bed.offset(46, -4, -4), bed.offset(57, -4, 4), Blocks.STONE);
        fill(level, bed.offset(46, -3, -4), bed.offset(57, -1, 4), Blocks.DIRT);
        fill(level, bed.offset(46, 0, -4), bed.offset(57, 0, 4), Blocks.GRASS_BLOCK);
        var rim = bed.east(48);
        var sandstone = net.minecraft.core.registries.BuiltInRegistries.BLOCK.getOptional(
                net.minecraft.resources.ResourceLocation.parse("biomesoplenty:white_sandstone")).orElse(Blocks.SANDSTONE);
        var state = sandstone.defaultBlockState();
        test.assertTrue(NuclearSurface.natural(state) && NuclearSurface.rock(state) && !NuclearSurface.softSoil(state),
                "sandstone forms a hard bed");
        test.assertTrue(NuclearSurface.finish(state, rim, 1) == Blocks.TINTED_GLASS, "strong heat vitrifies sandstone");
        var substrates = List.of(Blocks.STONE, Blocks.DEEPSLATE, sandstone, Blocks.TERRACOTTA);
        for (int i = 0; i < substrates.size(); i++) set(level, rim.south(i + 1).below(), substrates.get(i));
        set(level, rim.north(), Blocks.SANDSTONE);
        var shielded = bed.west(48);
        set(level, shielded, Blocks.GRASS_BLOCK);
        fill(level, bed.offset(-30, -2, -1), bed.offset(-30, 2, 1), Blocks.BEDROCK);
        var crest = bed.north(30).above(39);
        fill(level, bed.north(30), crest.below(), Blocks.TERRACOTTA);
        set(level, crest, Blocks.GRASS_BLOCK);
        var context = new Explosion(level, null, center.x, center.y, center.z, 12, false, Explosion.BlockInteraction.DESTROY);
        var blocks = new BlastBlocks(level, context, new SplittableRandom(72), 0, 0);
        try (var view = new IgnitionTerrain(blocks, center, 80)) {
            var crater = crater(view, center, false, .5, 72);
            while (!crater.carved()) crater.advance(500, 128, 1024);
            while (!crater.finished()) crater.finishSurface(128, 1024);
        }
        for (var q : List.of(bed.east(46), rim)) {
            test.assertTrue(level.isEmptyBlock(q) && level.isEmptyBlock(q.below())
                    && level.getBlockState(q.below(2)).is(Blocks.DIRT), "two-layer shoulder at " + q);
        }
        for (int i = 0; i < substrates.size(); i++) {
            var q = rim.south(i + 1);
            test.assertTrue(level.isEmptyBlock(q) && level.getBlockState(q.below()).is(substrates.get(i))
                    && level.getBlockState(q.below(2)).is(Blocks.DIRT), "stripping stopped at " + substrates.get(i));
        }
        test.assertTrue(level.getBlockState(rim.north()).is(Blocks.SANDSTONE)
                && level.getBlockState(rim.north().below()).is(Blocks.DIRT), "dirt under a hard cap survived");
        test.assertTrue(level.getBlockState(shielded).is(Blocks.GRASS_BLOCK)
                && level.getBlockState(bed.east(57)).is(Blocks.GRASS_BLOCK), "shadow and outer soil survived");
        test.assertTrue(level.isEmptyBlock(crest) && level.getBlockState(crest.below()).is(Blocks.TERRACOTTA)
                && level.isEmptyBlock(crest.below(5)), "elevated soil and stone followed their 3D ranges");
        for (var block : List.of(Blocks.DIRT, Blocks.GRASS_BLOCK, Blocks.COARSE_DIRT, Blocks.PODZOL, Blocks.MYCELIUM,
                Blocks.ROOTED_DIRT, Blocks.MUD, Blocks.SAND, Blocks.RED_SAND, Blocks.GRAVEL, Blocks.CLAY,
                Blocks.FARMLAND, Blocks.DIRT_PATH, Blocks.SOUL_SAND, Blocks.SOUL_SOIL))
            test.assertTrue(NuclearSurface.softSoil(block.defaultBlockState()), "expected soft soil " + block);
        for (var block : List.of(Blocks.STONE, Blocks.DEEPSLATE, Blocks.SANDSTONE, Blocks.RED_TERRACOTTA,
                Blocks.IRON_ORE, Blocks.OAK_LOG, Blocks.OAK_PLANKS, Blocks.GLASS, Blocks.CHEST, Blocks.WATER, Blocks.LAVA))
            test.assertTrue(!NuclearSurface.softSoil(block.defaultBlockState()), "unexpected soft soil " + block);
        test.succeed();
    }

    @GameTest(template = ARENA, skyAccess = true, batch = "nuclear_crater")
    public static void resistantCraterAndExposedFinish(GameTestHelper test) {
        var level = test.getLevel();
        var p = test.absolutePos(new BlockPos(56, 53, 36));
        var center = Vec3.atBottomCenterOf(p.above());
        fill(level, p.offset(-43, -39, -31), p.offset(43, 0, 31), Blocks.STONE_BRICKS);
        fill(level, p.offset(-43, -14, 9), p.offset(43, 0, 11), Blocks.STONE);
        fill(level, p.offset(-5, -10, -4), p.offset(-5, 3, 4), Blocks.BEDROCK);
        set(level, p.east(2), Blocks.OBSIDIAN);
        set(level, p.offset(29, -3, 27), Blocks.STONE);
        set(level, p, Blocks.CHEST);
        var inventory = (net.minecraft.world.level.block.entity.ChestBlockEntity) level.getBlockEntity(p);
        inventory.setItem(0, net.minecraft.world.item.Items.DIAMOND.getDefaultInstance());
        var ctx =
                new Explosion(level, null, center.x, center.y, center.z, 32, false, Explosion.BlockInteraction.DESTROY);
        BlastBlocks blocks;
        var previousSetting = ModConfigs.SHIELD_RESISTANCE_THRESHOLD.get();
        try {
            ModConfigs.SHIELD_RESISTANCE_THRESHOLD.set(1200.0);
            blocks = new BlastBlocks(level, ctx, new SplittableRandom(820), 0, 0);
        } finally {
            ModConfigs.SHIELD_RESISTANCE_THRESHOLD.set(previousSetting);
        }
        var view = new IgnitionTerrain(blocks, center, 150);
        checkInteriorSection(test, blocks, p);
        var crater = crater(view, center, false, 1, 820);
        for (int age = 0; age < 6; age++) {
            int tick = age;
            test.runAfterDelay(age + 1, () -> {
                try (var scope = blocks.limitDrops()) {
                    while (crater.ready(tick * 30)) crater.advance(tick * 30, 512, 2048);
                }
                test.assertTrue(
                        level.getBlockState(p.west(5)).is(Blocks.BEDROCK)
                                && level.getBlockState(p.east(2)).is(Blocks.OBSIDIAN)
                                && (tick == 0 || level.isEmptyBlock(p.west(7).below(2)) && level.isEmptyBlock(p.east(5).below())),
                        "hard panels survive direct excavation on both sides");
            });
        }
        test.runAfterDelay(7, () -> {
            boolean previous = ModConfigs.ALTER_BLOCK_MATERIALS.get();
            try (var scope = blocks.limitDrops()) {
                ModConfigs.ALTER_BLOCK_MATERIALS.set(true);
                while (!crater.finished()) crater.finishSurface(64, 512);
            } finally {
                ModConfigs.ALTER_BLOCK_MATERIALS.set(previous);
                view.close();
            }
            for (var q : BlockPos.betweenClosed(p.offset(0, -10, 9), p.offset(12, 0, 11))) {
                test.assertTrue(level.isEmptyBlock(q), "unshielded stone vaporized at " + q);
            }
            test.assertTrue(level.isEmptyBlock(p.offset(29, -3, 27)), "stone excavated beyond plasma radius");
            int finish = 0;
            for (var q : BlockPos.betweenClosed(p.offset(-43, -39, -31), p.offset(43, 0, 31))) {
                var state = level.getBlockState(q);
                test.assertTrue(!state.is(Blocks.SOUL_FIRE) && !state.is(Blocks.SOUL_SOIL), "soul blocks at " + q);
                if (!(state.is(Blocks.BASALT)
                        || state.is(Blocks.BLACKSTONE)
                        || state.is(Blocks.MAGMA_BLOCK)
                        || state.is(Blocks.BLACK_STAINED_GLASS)
                        || state.is(Blocks.TUFF))) continue;
                boolean exposed = false;
                for (var face : BlastBlocks.FACES) {
                    var adjacent = level.getBlockState(q.relative(face));
                    exposed |= adjacent.isAir() || adjacent.is(Blocks.SOUL_FIRE);
                }
                test.assertTrue(exposed, "buried voxel received a crater finish at " + q);
                finish++;
            }
            test.assertTrue(
                    finish > 100 && level.isEmptyBlock(p.below(8)),
                    "deep finished crater, faces=" + finish + " center=" + level.getBlockState(p.below(8)));
            test.assertTrue(
                    level.getEntitiesOfClass(ItemEntity.class, new AABB(p).inflate(40))
                            .isEmpty(),
                    "chest and terrain vaporized without loot");
            test.succeed();
        });
    }

    private static void checkInteriorSection(GameTestHelper test, BlastBlocks blocks, BlockPos anchor) {
        var level = blocks.level;
        var chunk = level.getChunkAt(anchor);
        int y = (level.getMaxBuildHeight() - 16) & ~15;
        var base = new BlockPos(chunk.getPos().getMinBlockX(), y, chunk.getPos().getMinBlockZ());
        fill(level, base, base.offset(15, 15, 15), Blocks.STONE);
        var section = chunk.getSection(level.getSectionIndex(y));
        var palette = section.getStates();
        var biomes = section.getBiomes();
        try (var snapshot = new IgnitionTerrain(blocks, Vec3.atCenterOf(base), 32)) {
            var writer = new RockColumns(snapshot);
            for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++)
                writer.excavate(chunk, base.getX() + x, base.getZ() + z, y, y + 15, false, true);
            writer.flush();
            test.assertTrue(section.hasOnlyAir() && !palette.maybeHas(s -> !s.isAir())
                    && section.getStates() == palette && section.getBiomes() == biomes,
                    "whole core section retains its containers and collapses to the air palette");
            test.assertTrue(snapshot.getBlockState(base).is(Blocks.STONE)
                    && chunk.getHeight(Heightmap.Types.WORLD_SURFACE, base.getX(), base.getZ()) < y,
                    "whole section clear preserves the ignition snapshot and updates the roof");
        }
    }

    @GameTest(template = ARENA, skyAccess = true, batch = "nuclear_lighting")
    public static void plasmaUpdatesHeightmapsAndLight(GameTestHelper test) {
        var level = test.getLevel();
        var anchor = test.absolutePos(new BlockPos(60, 32, 36));
        // Keep the full 22-block-deep lighting fixture under open sky in a shared GameTest world.
        int surface = StrikeDestructionGameTests.highestSurface(level, anchor.offset(-22, 0, -22), anchor.offset(22, 0, 22));
        var p = anchor.atY(Math.max(anchor.getY(), surface + 22));
        fill(level, p.offset(-22, -22, -22), p.offset(22, 0, 22), Blocks.STONE);
        var lamp = p.below(15);
        set(level, lamp, Blocks.GLOWSTONE);
        Vec3 center = Vec3.atBottomCenterOf(p.above());
        var ctx =
                new Explosion(level, null, center.x, center.y, center.z, 20, false, Explosion.BlockInteraction.DESTROY);
        var blocks = new BlastBlocks(level, ctx, new SplittableRandom(301), 0, 0);
        var view = new IgnitionTerrain(blocks, center, 80);
        var crater = crater(view, center, false, 20. / 46, 301);
        try (var drops = blocks.limitDrops()) {
            while (!crater.carved()) crater.advance(500, 512, 2048);
            view.close();
        }
        var floor = p;
        while (level.isEmptyBlock(floor)) floor = floor.below();
        var chunk = level.getChunkAt(floor);
        for (var map : List.of(
                Heightmap.Types.MOTION_BLOCKING,
                Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                Heightmap.Types.OCEAN_FLOOR,
                Heightmap.Types.WORLD_SURFACE)) {
            test.assertTrue(
                    chunk.getHeight(map, p.getX(), p.getZ()) == floor.getY(), "updated crater height for " + map);
        }
        var skySample = floor.above();
        awaitLighting(test, p, 22, () -> level.getBrightness(LightLayer.SKY, skySample) == 15
                && level.getBrightness(LightLayer.BLOCK, lamp.above()) == 14, "crater floor sky 15 and lamp neighbor 14");
        test.succeed();
    }

    private static void awaitLighting(GameTestHelper test, BlockPos center, int radius,
            BooleanSupplier expected, String description) {
        var level = test.getLevel();
        var light = level.getChunkSource().getLightEngine();
        var barriers = new ArrayList<CompletableFuture<?>>();
        for (int x = (center.getX() - radius) >> 4; x <= (center.getX() + radius) >> 4; x++)
            for (int z = (center.getZ() - radius) >> 4; z <= (center.getZ() + radius) >> 4; z++)
                barriers.add(light.waitForPendingTasks(x, z));
        var done = CompletableFuture.allOf(barriers.toArray(CompletableFuture[]::new));
        long deadline = System.nanoTime() + 5_000_000_000L;
        level.getServer().managedBlock(() -> {
            light.tryScheduleUpdate();
            return System.nanoTime() >= deadline || (done.isDone() && !light.hasLightWork() && expected.getAsBoolean());
        });
        test.assertTrue(done.isDone() && !done.isCompletedExceptionally() && expected.getAsBoolean(), description);
    }

    @GameTest(template = ARENA, skyAccess = true, batch = "section_lighting", timeoutTicks = 200)
    public static void clearedSectionRelights(GameTestHelper test) {
        var level = test.getLevel();
        var chunk = level.getChunkAt(test.absolutePos(new BlockPos(60, 32, 36)));
        var base = new BlockPos(chunk.getPos().getMinBlockX(), 128, chunk.getPos().getMinBlockZ());
        var end = base.offset(15, 15, 15);
        var mid = base.offset(8, 8, 8);
        fill(level, base, end, Blocks.STONE);
        awaitLighting(test, mid, 0, () -> level.getBrightness(LightLayer.SKY, mid) == 0, "opaque section");
        var center = mid.getCenter();
        var context = new Explosion(level, null, center.x, center.y, center.z, 16, false, Explosion.BlockInteraction.DESTROY);
        var blocks = new BlastBlocks(level, context, new SplittableRandom(301), 0, 0);
        try (var view = new IgnitionTerrain(blocks, Vec3.atCenterOf(mid), 32)) {
            var writer = new RockColumns(view);
            for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++)
                writer.excavate(chunk, base.getX() + x, base.getZ() + z, base.getY(), end.getY(), false, true);
            writer.flush();
        }
        awaitLighting(test, mid, 0, () -> level.getBrightness(LightLayer.SKY, mid) == 15, "relit section");
        for (var pos : BlockPos.betweenClosed(base, end))
            test.assertTrue(level.isEmptyBlock(pos) && level.getBrightness(LightLayer.SKY, pos) == 15
                    && level.getBrightness(LightLayer.BLOCK, pos) == 0, "cleared section light at " + pos);
        test.succeed();
    }

    @GameTest(template = ARENA, skyAccess = true, batch = "nuclear_emp")
    public static void empDeadlineAndSingleHit(GameTestHelper test) {
        var level = test.getLevel();
        var origin = test.absolutePos(new BlockPos(40, 24, 36));
        var center = Vec3.atCenterOf(origin);
        var device = origin.east(54);
        set(level, device, Blocks.REDSTONE_LAMP);
        var blast = new NuclearDestruction(level, center, FISSION, null, null, level.getGameTime(), 173, 1);
        blast.impact(ModConfigs.destructionMaxBlocksPerTick());
        for (int i = 1; i <= 10; i++) test.runAfterDelay(i, () -> blast.clock(3000));
        test.runAfterDelay(12, () -> {
            test.assertTrue(level.getBlockState(device).is(Blocks.REDSTONE_LAMP), "fission left electronics intact");
            var emp = new NuclearDestruction(level, center, FUSION, null, null, level.getGameTime(), 177, 1);
            emp.impact(ModConfigs.destructionMaxBlocksPerTick());
            for (int i = 1; i <= 9; i++) test.runAfterDelay(i, () -> emp.clock(3000));
            test.runAfterDelay(10, () -> {
                test.assertTrue(level.isEmptyBlock(device), "fusion reached device before deadline");
                set(level, device, Blocks.REDSTONE_LAMP);
                set(level, device.north(), Blocks.OBSERVER);
                emp.clock(3000);
            });
            test.runAfterDelay(12, () -> {
                emp.clock(3000);
                test.assertTrue(
                        level.getBlockState(device).is(Blocks.REDSTONE_LAMP)
                                && level.getBlockState(device.north()).is(Blocks.OBSERVER),
                        "new and replaced devices survived after tick 9");
                blast.close();
                emp.close();
                test.succeed();
            });
        });
    }

    @GameTest(template = ARENA, skyAccess = true, batch = "nuclear_dense_flash")
    public static void deferredFlashRetainsOriginalOccluders(GameTestHelper test) {
        var level = test.getLevel();
        var p = test.absolutePos(new BlockPos(58, 24, 36));
        var center = Vec3.atCenterOf(p);
        // Other terrain fixtures can build above the template ceiling. Establish the open
        // sky this surface-scan fixture requires before snapshotting the wall and ice.
        for (var column : BlockPos.betweenClosed(p.offset(-30, 0, -8), p.offset(30, 0, 8))) {
            int top = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE,
                    column.getX(), column.getZ());
            for (int y = p.getY() + 1; y < top; y++) {
                var pos = column.atY(y);
                if (!level.isEmptyBlock(pos)) level.setBlock(pos, Blocks.AIR.defaultBlockState(), 2);
            }
        }
        // Force more targets than fit in the prompt pass, all in the shadow of this wall.
        var wall = p.east(3);
        fill(level, wall.offset(0, -3, -8), wall.offset(2, 3, 8), Blocks.STONE);
        fill(level, p.offset(13, 0, -8), p.offset(30, 0, 8), Blocks.ICE);
        fill(level, p.offset(-30, 0, -8), p.offset(-13, 0, 8), Blocks.ICE);
        var ctx =
                new Explosion(level, null, center.x, center.y, center.z, 1, false, Explosion.BlockInteraction.DESTROY);
        var blocks = new BlastBlocks(level, ctx, new SplittableRandom(88), 0, 0);
        var view = new IgnitionTerrain(blocks, center, 40);
        var flash = new ThermalFlash(view, new BlastSight(blocks, center), center, 40);
        try (var scope = blocks.limitDrops()) {
            flash.advance(8, 8);
            test.assertTrue(!flash.finished(), "dense flash spans scheduler quanta");
            fill(level, wall.offset(0, -3, -8), wall.offset(2, 3, 8), Blocks.AIR);
            while (!flash.finished()) flash.advance(8, 8);
        }
        view.close();
        for (int z = -8; z <= 8; z++) {
            test.assertTrue(
                    level.getBlockState(p.offset(13, 0, z)).is(Blocks.ICE), "pre-carve wall still cast a shadow");
            test.assertTrue(level.isEmptyBlock(p.offset(-13, 0, z)), "exposed face evaporated");
        }
        test.succeed();
    }

    @GameTest(template = ARENA, skyAccess = true, batch = "nuclear_pulse")
    public static void empDeduplicatesEntitiesAndDevices(GameTestHelper test) {
        var level = test.getLevel();
        var arena = test.absolutePos(new BlockPos(52, 24, 36));
        // The device must belong to the tick-zero chunk and leave the westward cow sight line open.
        var p = new BlockPos((arena.getX() & ~15) + 8, arena.getY(), (arena.getZ() & ~15) + 8);
        var center = Vec3.atCenterOf(p);
        var ctx =
                new Explosion(level, null, center.x, center.y, center.z, 1, false, Explosion.BlockInteraction.DESTROY);
        var blocks = new BlastBlocks(level, ctx, new SplittableRandom(202), 0, 0);
        var emp = new FusionEmp(
                blocks,
                new BlastSight(blocks, center),
                center,
                76,
                level.damageSources().lightningBolt());
        var open = cow(level, p.west(5));
        var sheltered = cow(level, p.east(8));
        fill(level, p.offset(3, -1, -3), p.offset(4, 4, 3), Blocks.STONE);
        var device = p.north(4);
        set(level, device, Blocks.OBSERVER);
        emp.pulse(0, 3000);
        test.assertTrue(
                open.getHealth() == 196 && sheltered.getHealth() == 200 && level.isEmptyBlock(device),
                "prompt EMP and cover");
        set(level, device, Blocks.OBSERVER);
        for (int t = 0; t <= 9; t++) {
            open.invulnerableTime = 0;
            emp.pulse(t, 3000);
        }
        test.assertTrue(
                open.getHealth() == 196 && level.getBlockState(device).is(Blocks.OBSERVER),
                "visited targets were not hit twice");
        var late = cow(level, p.north(6));
        emp.pulse(10, 3000);
        test.assertTrue(late.getHealth() == 200, "no electric hit after tick 9");
        test.succeed();
    }

    @GameTest(template = ARENA, skyAccess = true, batch = "nuclear_clock", timeoutTicks = 400)
    public static void machClockWithTerrainBacklog(GameTestHelper test) {
        var level = test.getLevel();
        var p = test.absolutePos(new BlockPos(56, 24, 38));
        var center = Vec3.atCenterOf(p);
        var open = new DamageRecordingCow(level, p.west(46));
        var covered = new DamageRecordingCow(level, p.east(46));
        fill(level, p.offset(35, -3, -4), p.offset(38, 5, 4), Blocks.BEDROCK);
        double distance = open.getBoundingBox().getCenter().distanceTo(center);
        var payload = new ArrayList<StrikeDestructionEvent>();
        Consumer<StrikeDestructionEvent> listener = payload::add;
        NeoForge.EVENT_BUS.addListener(StrikeDestructionEvent.class, listener);
        int budget = ModConfigs.destructionMaxBlocksPerTick();
        ModConfigs.DESTRUCTION_MAX_BLOCKS_PER_TICK.set(250);
        boolean previousShielding = ModConfigs.ENTITY_DAMAGE_SHIELDING.get();
        try {
            ModConfigs.ENTITY_DAMAGE_SHIELDING.set(true);
            StrikeDestructionManager.trigger(level, center, FISSION, null, null);
        } finally {
            ModConfigs.ENTITY_DAMAGE_SHIELDING.set(previousShielding);
            NeoForge.EVENT_BUS.unregister(listener);
        }
        float flashed = open.received;
        double range = payload.getFirst().outerRadius() * 145 / 180;
        int cross = 1;
        while (StrikeWaveMath.shockRadius(cross, range, 1) < distance) cross++;
        long emission = level.getGameTime();
        int arrival = cross;
        Consumer<ServerTickEvent.Post> observer = new Consumer<>() {
            public void accept(ServerTickEvent.Post event) {
                long age = level.getGameTime() - emission;
                if (age > arrival) return;
                if (age == arrival) {
                    NeoForge.EVENT_BUS.unregister(this);
                    ModConfigs.DESTRUCTION_MAX_BLOCKS_PER_TICK.set(budget);
                    double full = open.received - flashed, reduced = covered.received;
                    test.assertTrue(
                            full > 0 && Math.abs(reduced / full - .30) < .001,
                            "covered/open shock damage " + reduced + "/" + full);
                    test.assertTrue(
                            open.getDeltaMovement().x < 0 && open.getDeltaMovement().y > 0,
                            "radial shock impulse on crossing tick");
                } else
                    test.assertTrue(
                            open.received == flashed && covered.received == 0,
                            "shock arrived too early at " + age);
            }
        };
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, ServerTickEvent.Post.class, observer);
        test.succeedWhen(() -> test.assertTrue(
                level.getGameTime() - emission > arrival
                        && covered.received > 0
                        && StrikeDestructionManager.activeTasks(level) == 0,
                "waves completed"));
    }

    @GameTest(template = ARENA, skyAccess = true, batch = "nuclear_surface")
    public static void threeFrontsAndSurfaceDepth(GameTestHelper test) {
        var level = test.getLevel();
        for (var preset : List.of(FISSION, FUSION)) {
            for (double scale : new double[] {.25, 1, 2}) {
                var dim = StrikeWaveMath.Variation.sample(preset, new SplittableRandom(100));
                double ring = dim.groundRing(preset, scale), range = ring * CraterProfile.RANGE_PER_RING, ticks = StrikeWaveMath.nuclearWaveTicks(dim.duration());
                var profile = new CraterProfile(preset == FUSION, scale, ring, ticks, 100);
                test.assertTrue(profile.arrival(range) <= dim.duration() * .10
                                && profile.arrival(range * .5) <= 9,
                        "sustained front reached mid-field and rim on the accelerated clock");
                for (int t = 1; t <= ticks; t++) {
                    double r = StrikeWaveMath.sustainedRadius(t, range, ring, ticks);
                    if (r == range) break;
                    test.assertTrue(
                            StrikeWaveMath.nuclearDustFront(t, ring, ticks) < r
                                    && r
                                            < StrikeWaveMath.shockRadius(
                                                    t,
                                                    dim.shockRange(preset, scale),
                                                    StrikeWaveMath.machExcess(preset)),
                            "front order at tick " + t);
                }
            }
        }
        for (var preset : List.of(FISSION, FUSION)) {
            // Widest and shortest allowed plume gives the fastest sustained front at maximum radius.
            var fast = new StrikeWaveMath.Variation(1, 1, (int) Math.ceil(.90 * preset.duration), 1.08);
            double ring = fast.groundRing(preset, 2);
            for (int t = 1; t <= fast.duration(); t++) {
                double front = StrikeWaveMath.sustainedRadius(t, ring * CraterProfile.RANGE_PER_RING,
                        ring, StrikeWaveMath.nuclearWaveTicks(fast.duration()));
                test.assertTrue(front < StrikeWaveMath.shockRadius(t, fast.shockRange(preset, 2),
                        StrikeWaveMath.machExcess(preset)), "Mach front leads the widest fast plume");
            }
        }
        var anchor = test.absolutePos(new BlockPos(58, 24, 36));
        // The tested wall and deck stand in open air above a ten-block sand bed.
        // Other GameTest batches can leave masonry over the template in the shared world.
        int surface = StrikeDestructionGameTests.highestSurface(level, anchor.offset(-46, 0, -46), anchor.offset(46, 0, 46));
        var p = anchor.atY(Math.max(anchor.getY(), surface + 11));
        Vec3 center = Vec3.atCenterOf(p);
        var context =
                new Explosion(level, null, center.x, center.y, center.z, 1, false, Explosion.BlockInteraction.DESTROY);
        var blocks = new BlastBlocks(level, context, new SplittableRandom(741), 0, 0);
        fill(level, p.offset(-46, -10, -46), p.offset(46, 0, 46), Blocks.SAND);
        fill(level, p.offset(5, 2, -2), p.offset(8, 2, 2), Blocks.OAK_PLANKS);
        fill(level, p.offset(5, 6, -2), p.offset(8, 6, 2), Blocks.OAK_PLANKS);
        set(level, p.east(8).above(4), Blocks.STONE_BRICKS);
        fill(level, p.offset(16, 1, -2), p.offset(17, 12, 0), Blocks.STONE_BRICKS);
        set(level, p.offset(12, 18, -2), Blocks.IRON_BLOCK);
        set(level, p.offset(-15, 3, 0), Blocks.BEDROCK);
        set(level, p.offset(-25, 5, 0), Blocks.STONE_BRICKS);
        set(level, p.offset(3, 0, 3), Blocks.BEDROCK);
        var modded = com.aeroseira.cbcstratagems.registry.ModBlocks.STRATAGEM_TERMINAL.get();
        var terminal = p.offset(-3, 0, 3);
        set(level, terminal, modded);
        level.setBlock(
                terminal.north(),
                modded.defaultBlockState()
                        .setValue(
                                com.aeroseira.cbcstratagems.block.StratagemTerminalBlock.PART,
                                net.minecraft.world.level.block.state.properties.BedPart.HEAD),
                FLAGS);
        var view = new IgnitionTerrain(blocks, center, 50);
        var c = crater(view, center, false, .25, 741);
        try (var scope = blocks.limitDrops()) {
            while (!c.carved()) c.advance(500, 64, 512);
            while (!c.finished()) c.finishSurface(64, 512);
        }
        view.close();
        test.assertTrue(
                level.isEmptyBlock(p.east(6).above(2))
                        && level.isEmptyBlock(p.east(6).above(6))
                        && level.isEmptyBlock(p.east(8).above(4)),
                "separated bridge decks, wall and roof removed");
        test.assertTrue(
                level.isEmptyBlock(p.offset(6, 0, 6)), "core removes sand behind a diagonal shield");
        test.assertTrue(
                level.isEmptyBlock(terminal) && level.isEmptyBlock(terminal.north()),
                "modded terminal and its matching half are excavated");
        test.assertTrue(
                level.isEmptyBlock(p.offset(-6, 0, 6)),
                "ordinary modded collision transmits into the sand behind it");
        test.assertTrue(level.isEmptyBlock(p.offset(17, 12, -1)) && level.isEmptyBlock(p.offset(12, 18, -2)),
                "sustained front removes tall distant masonry and high metal deck");
        test.assertTrue(level.getBlockState(p.offset(-15, 3, 0)).is(Blocks.BEDROCK)
                        && level.getBlockState(p.offset(-25, 5, 0)).is(Blocks.STONE_BRICKS),
                "bedrock blocks transmission to distant masonry");
        for (var q : BlockPos.betweenClosed(p.offset(-46, 0, -46), p.offset(46, 0, 46))) {
            if (q.distSqr(p) > 44 * 44) test.assertTrue(!level.isEmptyBlock(q), "outer sand pockmark at " + q);
        }
        var profile = new CraterProfile(true, 1, 150, 300, 741);
        int last = 100;
        for (int r = 0; r <= profile.range + 3; r++) {
            double d = profile.depth(r, 0);
            int step = (int) Math.round(d);
            test.assertTrue(r == 0 || last - step >= 0 && last - step <= 1, "continuous bowl at " + r);
            if (r == Math.round((profile.core + profile.strongRange) / 2)) test.assertTrue(step >= 4, "shoulder still cuts terrain");
            if (r >= profile.strongRange) test.assertTrue(d == 0, "outer ground stays smooth");
            last = step;
        }
        test.succeed();
    }

    @GameTest(template = ARENA, skyAccess = true, batch = "nuclear_wave_bands")
    public static void sustainedShoulderAndFragileBand(GameTestHelper test) {
        forestBands(test, FISSION);
    }

    private static void forestBands(GameTestHelper test, StrikeImpactVfxPreset preset) {
        var level = test.getLevel();
        double scale = .25;
        var variation = StrikeWaveMath.Variation.sample(preset, new SplittableRandom(721));
        var profile = new CraterProfile(preset == FUSION, scale, variation.groundRing(preset, scale), 100, 721);
        double width = profile.timberRange - profile.strongRange;
        int edge = (int) Math.ceil(variation.fragileRange(preset, scale));
        var anchor = test.absolutePos(new BlockPos(52, 28, 35));
        // Prior batches can leave a floating stone ceiling above the template. Keep both
        // the outdoor tree bed and the lower-hemisphere probes above that terrain.
        int terrain = StrikeDestructionGameTests.highestSurface(level, anchor.offset(-2, 0, -20), anchor.offset(edge + 2, 0, 17));
        var base = anchor.atY(Math.max(anchor.getY(), terrain + edge + 8));
        var center = Vec3.atBottomCenterOf(base.above());
        var bed = preset == FUSION ? Blocks.SAND : Blocks.STONE;
        fill(level, base.offset(-2, -5, -17), base.offset(edge + 2, 0, 17), bed);
        var shoulder = base.east((int) ((profile.core + profile.strongRange) / 2)).above();
        set(level, shoulder, Blocks.STONE_BRICKS);

        var trees = new ArrayList<BlockPos>();
        for (int x = (int) profile.strongRange; x <= profile.timberRange; x++) {
            for (int z = -15; z <= 15; z += 3) {
                double r = Math.hypot(x, z);
                if (r < profile.strongRange + .03 * width || r >= profile.timberRange) continue;
                var root = base.offset(x, 1, z);
                fill(level, root, root.above(5), Blocks.OAK_LOG);
                leaves(level, root.above(6));
                set(level, root.south(), Blocks.OAK_PLANKS);
                set(level, root.south(2), Blocks.STONE_BRICKS);
                trees.add(root);
            }
        }

        int bareRadius = (int) ((preset == FUSION ? 220 : 160) * scale);
        var bareTrees = new ArrayList<BlockPos>();
        for (int z = -6; z <= 6; z += 3) {
            var root = base.offset(bareRadius, 1, z);
            fill(level, root, root.above(5), Blocks.BIRCH_LOG);
            for (int h = 6; h <= edge; h++) leaves(level, root.above(h));
            set(level, root.south(), Blocks.GLASS);
            // Neighbor updates from shattered glass must not uproot an otherwise missed bush.
            var bush = root.south(2);
            set(level, bush.below(), Blocks.SAND);
            set(level, bush, Blocks.DEAD_BUSH);
            test.assertTrue(level.getBlockState(bush).canSurvive(level, bush), "supported fringe bush");
            bareTrees.add(root);
        }
        // An open column beside the raised test bed samples the lower hemisphere at two heights.
        var inside = base.offset((int) profile.strongRange - 3, -2, -19);
        int drop = (int) Math.ceil(Math.sqrt(profile.timberRange * profile.timberRange
                - (inside.getX() - base.getX()) * (inside.getX() - base.getX()) - 19 * 19)) + 2;
        var below = inside.atY(base.getY() - drop);
        var beyond = base.east(edge + 2).above();
        var above = base.east(bareRadius).north(9).above(edge);
        for (var q : List.of(inside, below)) set(level, q, Blocks.OAK_LOG);
        for (var q : List.of(above, beyond)) set(level, q, Blocks.GLASS);

        var blast = new NuclearDestruction(level, center, preset, null, null, level.getGameTime() - 500, 721, scale);
        try {
            blast.impact(3000);
            while (blast.ready(500)) blast.advance(128, 1024);
            test.assertTrue(blast.finished(), "all terrain fronts completed");
        } finally {
            blast.close();
        }

        test.assertTrue(level.isEmptyBlock(shoulder) && level.isEmptyBlock(shoulder.below()), "shoulder cut");
        int[] total = new int[3], lost = new int[3];
        int plankLost = 0, plankKept = 0, stumps = 0;
        for (var root : trees) {
            double u = (Math.hypot(root.getX() - base.getX(), root.getZ() - base.getZ()) - profile.strongRange) / width;
            int band = u < .55 ? 0 : u < .87 ? 1 : 2;
            int standing = 0;
            for (int h = 0; h < 6; h++) {
                if (level.isEmptyBlock(root.above(h))) continue;
                test.assertTrue(h == standing, "floating log over a broken trunk at " + root.above(h));
                standing++;
            }
            lost[band] += 6 - standing;
            total[band] += 6;
            if (standing > 0 && standing < 6) stumps++;
            if (level.isEmptyBlock(root.south())) plankLost++;
            else if (standing == 0) plankKept++;
            double dx = root.getX() - base.getX(), dz = root.getZ() - base.getZ();
            double cut = preset == FUSION ? profile.soilDepth(Math.sqrt(dx * dx + dz * dz + .25),
                    0, profile.soilPitting(root.getX(), root.getZ(), dx, dz, profile.timberPatch(dx, dz))) : 0;
            int layers = (int) -Math.round(-cut);
            test.assertTrue(level.getBlockState(root.below(1 + layers)).is(bed)
                    && (layers == 0 || level.isEmptyBlock(root.below(layers))) && level.isEmptyBlock(root.above(6)),
                    "surface cut " + layers + " and stripped crown at " + root);
            if (u > .20) test.assertTrue(level.getBlockState(root.south(2)).is(Blocks.STONE_BRICKS),
                    "masonry survived beyond its threshold at " + root);
        }
        test.assertTrue(total[0] > 0 && total[1] > 0 && total[2] > 0 && lost[0] == total[0]
                        && lost[1] < total[1] && lost[1] * total[2] > lost[2] * total[1]
                        && stumps > 0 && plankLost > 0 && plankKept > 0,
                "lost logs " + java.util.Arrays.toString(lost) + " of " + java.util.Arrays.toString(total)
                        + ", partial trunks " + stumps + ", planks broken/standing beside felled trees " + plankLost + "/" + plankKept);
        for (var root : bareTrees) {
            for (int h = 0; h < 6; h++) test.assertTrue(level.getBlockState(root.above(h)).is(Blocks.BIRCH_LOG), "bare trunk");
            double range = variation.fragileRange(preset, scale);
            boolean crownHit = expectedMachContact(root.above(6), center, range, 721);
            for (int h = 6; h <= edge; h++)
                test.assertTrue(level.isEmptyBlock(root.above(h)) == crownHit, "partial outer crown at " + root.above(h));
            test.assertTrue(level.getBlockState(root.below()).is(bed)
                    && level.isEmptyBlock(root.south()) == expectedMachContact(root.south(), center, range, 721)
                    && level.isEmptyBlock(root.south(2)) == expectedMachContact(root.south(2), center, range, 721),
                    "outer bed or fragile patch at " + root);
        }
        test.assertTrue(level.isEmptyBlock(inside) && level.getBlockState(below).is(Blocks.OAK_LOG),
                "only the in-sphere log below ignition broke");
        test.assertTrue(level.getBlockState(above).is(Blocks.GLASS) && level.getBlockState(beyond).is(Blocks.GLASS),
                "glass above and beyond the fragile sphere survived");
        test.succeed();
    }

    private static boolean expectedMachContact(BlockPos p, Vec3 center, double range, long seed) {
        double u = Math.sqrt(p.distToCenterSqr(center)) / range;
        long patch = net.minecraft.util.Mth.getSeed(p.getX() >> 2, 0, p.getZ() >> 2) ^ seed;
        patch = (patch ^ (patch >>> 30)) * 0xbf58476d1ce4e5b9L;
        return (patch >>> 11) * 0x1.0p-53 < 1 - CraterProfile.smooth((u - .8) / .2);
    }

    @GameTest(template = ARENA, skyAccess = true, batch = "nuclear_rolling_front", timeoutTicks = 160)
    public static void rollingFrontPacketsAndExposedEntity(GameTestHelper test) {
        var level = test.getLevel();
        var top = test.absolutePos(new BlockPos(61, 22, 36));
        fill(level, top.offset(-34, 0, -34), top.offset(34, 0, 34), Blocks.DIRT);
        fill(level, top.offset(-34, 1, -34), top.offset(34, 3, -2), Blocks.DIRT);
        fill(level, top.offset(10, 1, 1), top.offset(12, 2, 2), Blocks.OAK_PLANKS);
        fill(level, top.offset(-8, 1, -4), top.offset(-8, 4, 4), Blocks.BEDROCK);
        fill(level, top.offset(-25, 1, 6), top.offset(-22, 1, 8), Blocks.OAK_PLANKS);
        var center = Vec3.atBottomCenterOf(top.above());
        var burstHeights = new java.util.HashMap<Long, Integer>();
        for (var q : BlockPos.betweenClosed(top.offset(-34, 0, -34), top.offset(34, 0, 34))) {
            burstHeights.put(ChunkPos.asLong(q.getX(), q.getZ()), level.getHeight(Heightmap.Types.WORLD_SURFACE, q.getX(), q.getZ()));
        }
        var observer = new StrikeDestructionGameTests.ParticleObserver(level);
        observer.moveTo(center.add(42, 3, 0));
        var blast = new NuclearDestruction(level, center, FISSION, null, null, level.getGameTime(), 721, .25);
        observer.observe(() -> blast.impact(3000));
        test.assertTrue(
                observer.packets.stream()
                        .anyMatch(packet -> packet instanceof ClientboundLevelParticlesPacket p
                                && p.getParticle() == ParticleTypes.EXPLOSION_EMITTER
                                && p.getX() == center.x),
                "nuclear center emitter");
        observer.packets.clear();
        var dim = StrikeWaveMath.Variation.sample(FISSION, new SplittableRandom(721));
        double ring = dim.groundRing(FISSION, .25), range = ring * CraterProfile.RANGE_PER_RING;
        var cows = new Cow[2];
        // Spawn after the fast shock and before first committed contact at this tile.
        int spawn = 4;
        boolean[] pushed = {false};
        for (int i = 1; i <= 145; i++) {
            int tick = i;
            test.runAfterDelay(tick, () -> {
                if (tick == spawn) {
                    cows[0] = cow(level, top.east(9).above());
                    cows[1] = cow(level, top.west(9).above());
                }
                observer.observe(() -> {
                    blast.clock(3000);
                    if (tick < spawn + 1) return;
                    float before = cows[0].getHealth();
                    while (blast.coreReady()) blast.carve(512, 2048);
                    while (blast.ready(tick)) blast.advance(64, 512);
                    if (before - cows[0].getHealth() >= 35 && cows[0].getDeltaMovement().x > 1.6) pushed[0] = true;
                });
                if (tick == 130) {
                    test.assertTrue(
                            cows[0].getHealth() < 200 && pushed[0] && Math.abs(cows[1].getHealth() - cows[0].getHealth()) < .001,
                            "rolling contact open=" + cows[0].getHealth() + " shielded=" + cows[1].getHealth()
                                    + " pushed=" + pushed[0]);
                }
            });
        }
        test.runAfterDelay(146, () -> {
            int quadrants = 0, puffs = 0, emitters = 0;
            for (var packet : observer.packets) {
                test.assertTrue(
                        packet instanceof ClientboundLevelParticlesPacket,
                        "wave used only the vanilla particle channel");
                var burst = (ClientboundLevelParticlesPacket) packet;
                double dx = burst.getX() - center.x, dz = burst.getZ() - center.z, r = Math.hypot(dx, dz);
                test.assertTrue(r <= range * 1.054 + 1, "burst stayed on the advancing annulus");
                var lip = burstHeights.get(ChunkPos.asLong((int) Math.floor(burst.getX()), (int) Math.floor(burst.getZ())));
                if (lip != null)
                    test.assertTrue(Math.abs(burst.getY() - lip - .4) < .001, "burst followed original lip at radius " + r);
                quadrants |= 1 << ((dx < 0 ? 1 : 0) + (dz < 0 ? 2 : 0));
                if (burst.getParticle() == ParticleTypes.EXPLOSION_EMITTER && r < range * .75) emitters++;
                if (burst.getParticle() == ParticleTypes.EXPLOSION && burst.getCount() >= 2 && r > range * .6) puffs++;
            }
            blast.close();
            test.assertTrue(
                    quadrants == 15 && emitters > 0 && puffs > 0,
                    "inner emitters and outer puffs around all four quadrants");
            test.succeed();
        });
    }

    @GameTest(template = ARENA, skyAccess = true, batch = "nuclear_fairness", timeoutTicks = 400)
    public static void concurrentNuclearBudget(GameTestHelper test) {
        var level = test.getLevel();
        var first = test.absolutePos(new BlockPos(29, 25, 36));
        var second = test.absolutePos(new BlockPos(92, 25, 36));
        // Both glass rings need the same open approach above any terrain left by earlier batches.
        int surface = StrikeDestructionGameTests.highestSurface(level, first.offset(-24, 0, -24), second.offset(24, 0, 24));
        int y = Math.max(first.getY(), surface + 25);
        var origins = List.of(first.atY(y), second.atY(y));
        var rings = new ArrayList<List<BlockPos>>();
        for (var origin : origins) {
            var glass = new ArrayList<BlockPos>();
            for (var p : BlockPos.betweenClosed(origin.offset(-24, 0, -24), origin.offset(24, 0, 24))) {
                if (p.distSqr(origin) < 14 * 14 || p.distSqr(origin) > 24 * 24) continue;
                set(level, p, Blocks.GLASS);
                glass.add(p.immutable());
            }
            rings.add(glass);
        }
        int previous = ModConfigs.destructionMaxBlocksPerTick();
        double scale = ModConfigs.destructionRadiusMultiplier();
        ModConfigs.DESTRUCTION_MAX_BLOCKS_PER_TICK.set(250);
        try {
            ModConfigs.DESTRUCTION_RADIUS_MULTIPLIER.set(.25);
            StrikeDestructionManager.trigger(level, Vec3.atCenterOf(origins.getFirst()), FISSION, null, null);
            StrikeDestructionManager.trigger(level, Vec3.atCenterOf(origins.getLast()), FUSION, null, null);
        } finally {
            ModConfigs.DESTRUCTION_RADIUS_MULTIPLIER.set(scale);
        }
        int[] previousCount = new int[2], firstChange = new int[2];
        int[] max = {0};
        long emission = level.getGameTime();
        test.onEachTick(() -> {
            int delta = 0;
            for (int i = 0; i < rings.size(); i++) {
                int cleared =
                        (int) rings.get(i).stream().filter(level::isEmptyBlock).count();
                if (cleared > 0 && firstChange[i] == 0) firstChange[i] = (int) (level.getGameTime() - emission);
                delta += cleared - previousCount[i];
                previousCount[i] = cleared;
            }
            max[0] = Math.max(max[0], delta);
        });
        test.succeedWhen(() -> {
            test.assertTrue(StrikeDestructionManager.activeTasks(level) == 0, "concurrent tasks still active");
            ModConfigs.DESTRUCTION_MAX_BLOCKS_PER_TICK.set(previous);
            test.assertTrue(
                    max[0] > 0 && max[0] <= 250 && previousCount[0] > 250 && previousCount[1] > 250,
                    "both blasts shared the per-tick edit limit, observed max " + max[0]);
            test.assertTrue(
                    firstChange[0] > 0 && firstChange[1] > 0 && Math.abs(firstChange[0] - firstChange[1]) <= 3,
                    "both blasts made early progress at ticks " + firstChange[0] + " and " + firstChange[1]);
        });
    }

    @GameTest(template = "bastion/mobs/empty", batch = "nuclear_protocol")
    public static void authoritativePacket(GameTestHelper test) {
        var level = test.getLevel();
        var shelf = test.absolutePos(new BlockPos(1, 22, 1));
        Vec3 origin = Vec3.atBottomCenterOf(shelf).add(2, 3, 0);
        float clearance;
        set(level, shelf, Blocks.STONE);
        try {
            // The nearest support is the edge of this shelf, 1.5 blocks sideways and 2 below ignition.
            clearance = (float) StrikeGroundContact.clearance(level, origin, 2.5);
            test.assertTrue(clearance == 2.5f, "sloping contact exactly at maximum reach");
            test.assertTrue(Double.isInfinite(StrikeGroundContact.clearance(level, origin, 2.49)), "outside sphere");
            test.assertTrue(StrikeGroundContact.clearance(level, Vec3.atCenterOf(shelf), 0) == 0, "buried ignition");
        } finally {
            set(level, shelf, Blocks.AIR);
        }
        for (var preset : StrikeImpactVfxPreset.values()) {
            var preview = new ClientboundStratagemImpactFxPacket(.5, 70, 3.25, preset.intensity, preset);
            var impact = new ClientboundStratagemImpactFxPacket(
                    .5, 70, 3.25, preset.intensity, preset, 7123, -9312, 1.75, 481L, clearance);
            var high = new ClientboundStratagemImpactFxPacket(
                    .5, 70, 3.25, preset.intensity, preset, 7123, -9312, 1.75, 481L, Float.POSITIVE_INFINITY);
            for (var packet : List.of(preview, impact, high)) {
                var buf = new RegistryFriendlyByteBuf(
                        Unpooled.buffer(), test.getLevel().registryAccess(), ConnectionType.NEOFORGE);
                try {
                    ClientboundStratagemImpactFxPacket.STREAM_CODEC.encode(buf, packet);
                    test.assertTrue(
                            packet.equals(ClientboundStratagemImpactFxPacket.STREAM_CODEC.decode(buf))
                                    && !buf.isReadable(),
                            "impact packet round trip");
                } finally {
                    buf.release();
                }
            }
            test.assertTrue(
                    ModPackets.PROTOCOL_VERSION.equals("28")
                            && Float.isNaN(preview.groundClearance())
                            && preview.emissionTick() == -1
                            && preview.radiusScale() == 1,
                    "preview timing defaults");
        }
        var packet = new BlastSurfacePacket(
                481L,
                new ChunkPos(-3, 14),
                4,
                7129,
                List.of(
                        new BlastSurfacePacket.Anchor(250, -12.5, Direction.NORTH, false, 127),
                        new BlastSurfacePacket.Anchor(0, -27.125, Direction.UP, true, 255)));
        var buf = new RegistryFriendlyByteBuf(
                Unpooled.buffer(), test.getLevel().registryAccess(), ConnectionType.NEOFORGE);
        try {
            BlastSurfacePacket.STREAM_CODEC.encode(buf, packet);
            test.assertTrue(
                    packet.equals(BlastSurfacePacket.STREAM_CODEC.decode(buf)) && !buf.isReadable(), "anchor codec");
            var crossing = new BlastArrivalPacket(481, 4);
            BlastArrivalPacket.STREAM_CODEC.encode(buf, crossing);
            test.assertTrue(crossing.equals(BlastArrivalPacket.STREAM_CODEC.decode(buf)) && !buf.isReadable(), "crossing codec");
        } finally {
            buf.release();
        }
        test.succeed();
    }

    @GameTest(template = "bastion/mobs/empty", batch = "nuclear_unloaded", timeoutTicks = 320)
    public static void unloadedBoundary(GameTestHelper test) {
        var level = test.getLevel();
        var p = test.absolutePos(BlockPos.ZERO);
        int cx = p.getX() >> 4, cz = p.getZ() >> 4;
        while (level.getChunkSource().getChunkNow(cx + 1, cz) != null) cx++;
        final int absent = cx + 1;
        var pos = new Vec3(absent * 16 - 1.5, level.getSeaLevel(), cz * 16 + 8);
        StrikeDestructionManager.trigger(level, pos, FUSION, null, null);
        test.succeedWhen(() -> {
            test.assertTrue(StrikeDestructionManager.activeTasks(level) == 0, "blast still active");
            test.assertTrue(level.getChunkSource().getChunkNow(absent, cz) == null, "absent neighbor stayed unloaded");
        });
    }

    @GameTest(template = ARENA, skyAccess = true, batch = "nuclear_latency_a", timeoutTicks = 3200)
    public static void fissionLatency(GameTestHelper test) {
        benchmark(test, FISSION, "stone");
    }

    @GameTest(template = ARENA, skyAccess = true, batch = "nuclear_latency_b", timeoutTicks = 3200)
    public static void fusionLatency(GameTestHelper test) {
        benchmark(test, FUSION, "mesa");
    }

    @GameTest(template = ARENA, skyAccess = true, batch = "nuclear_latency_c", timeoutTicks = 3200)
    public static void oceanLatency(GameTestHelper test) {
        benchmark(test, FISSION, "water");
    }

    @GameTest(template = ARENA, skyAccess = true, batch = "nuclear_latency_d", timeoutTicks = 4000)
    public static void overlapLatency(GameTestHelper test) {
        benchmark(test, FUSION, "overlap");
    }

    @GameTest(template = ARENA, skyAccess = true, batch = "forest_latency", timeoutTicks = 3200)
    public static void forestLatency(GameTestHelper test) {
        benchmark(test, FISSION, "forest");
    }

    @GameTest(template = ARENA, skyAccess = true, batch = "nuclear_mesa_shape")
    public static void mesaCrestFootAndBudgetDeterminism(GameTestHelper test) {
        var level = test.getLevel();
        var p = test.absolutePos(new BlockPos(58, 29, 38));
        int[] reference = null;
        for (int pass = 0; pass < 3; pass++) {
            fill(level, p.offset(-34, -15, -34), p.offset(34, 0, 34), Blocks.STONE);
            fill(level, p.offset(-34, 1, -34), p.offset(34, 12, 34), Blocks.AIR);
            fill(level, p.offset(2, 1, -23), p.offset(26, 12, 23), Blocks.ORANGE_TERRACOTTA);
            fill(level, p.offset(2, 4, -23), p.offset(26, 4, 23), Blocks.WHITE_TERRACOTTA);
            fill(level, p.offset(2, 8, -23), p.offset(26, 8, 23), Blocks.YELLOW_TERRACOTTA);
            var center = Vec3.atBottomCenterOf(pass == 2 ? p.offset(3, 13, 0) : p.above());
            var context = new Explosion(
                    level, null, center.x, center.y, center.z, 12, false, Explosion.BlockInteraction.DESTROY);
            var blocks = new BlastBlocks(level, context, new SplittableRandom(993), 0, 0);
            try (var view = new IgnitionTerrain(blocks, center, 75);
                    var drops = blocks.limitDrops()) {
                var flash = new ThermalFlash(view, new BlastSight(blocks, center), center, 42);
                var profile = new CraterProfile(true, .25, 37.5, 300, 993);
                // This fixture advances virtual ticks in a tight loop to compare edit budgets.
                // Worker scheduling is exercised separately against the same world blocks.
                int threads = ModConfigs.WORKER_THREADS.get();
                NuclearCrater crater;
                try {
                    ModConfigs.WORKER_THREADS.set(1);
                    crater = new NuclearCrater(view, center, profile, flash, (x, y, z, power, excavation) -> {}, null);
                } finally {
                    ModConfigs.WORKER_THREADS.set(threads);
                }
                int budget = pass == 0 ? 31 : 513;
                for (int t = 0; !crater.carved() || !flash.finished(); t++) {
                    test.assertTrue(t < 12000, "work cursor stalled");
                    if (crater.ready(t)) crater.advance(t, budget, budget * 4);
                    if (!flash.finished()) flash.advance(budget, budget * 4);
                }
                while (!crater.finished()) crater.finishSurface(budget, budget * 4);
            }
            int[] states = new int[49 * 49 * 28];
            int index = 0, cut = 0;
            for (int x = -24; x <= 24; x++)
                for (int z = -24; z <= 24; z++) {
                    boolean reachedAir = false;
                    for (int y = -15; y <= 12; y++) {
                        var q = p.offset(x, y, z);
                        var state = level.getBlockState(q);
                        test.assertTrue(!(state.is(Blocks.SOUL_FIRE) || state.is(Blocks.SOUL_SOIL)), "soul residue");
                        test.assertTrue(!reachedAir || state.isAir(), "undercut mesa at " + q);
                        reachedAir |= state.isAir();
                        if (x >= 2 && x <= 8 && Math.abs(z) <= 4 && y >= 8 && state.isAir()) cut++;
                        states[index++] = Block.getId(state);
                    }
                    int h = level.getHeight(Heightmap.Types.WORLD_SURFACE, p.getX() + x, p.getZ() + z);
                    int neighbors = Integer.MIN_VALUE;
                    for (var face : Direction.Plane.HORIZONTAL)
                        neighbors = Math.max(
                                neighbors,
                                level.getHeight(
                                        Heightmap.Types.WORLD_SURFACE,
                                        p.getX() + x + face.getStepX(),
                                        p.getZ() + z + face.getStepZ()));
                    test.assertTrue(h <= neighbors + 1, "isolated mesa spike");
                }
            test.assertTrue(cut > 40, "cliff top retreated for ignition " + pass);
            if (pass != 2)
                test.assertTrue(level.isEmptyBlock(p.offset(2, 7, 0)), "foot ignition peeled six crest layers");
            if (pass == 0) reference = states;
            if (pass == 1)
                test.assertTrue(
                        java.util.Arrays.equals(reference, states),
                        "same seed produced identical geology at 31 and 513 edits");
        }
        test.succeed();
    }

    @GameTest(template = ARENA, skyAccess = true, batch = "badlands_fission")
    public static void seaLevelFissionCutsTallBadlandsPillars(GameTestHelper test) {
        badlandsPillars(test, FISSION);
    }

    @GameTest(template = ARENA, skyAccess = true, batch = "badlands_fusion")
    public static void seaLevelFusionCutsTallBadlandsPillars(GameTestHelper test) {
        badlandsPillars(test, FUSION);
    }

    private static void badlandsPillars(GameTestHelper test, StrikeImpactVfxPreset preset) {
        var level = test.getLevel();
        boolean fusion = preset == FUSION;
        // Keep the full-size strikes clear of the other test arenas.
        var bed = test.absolutePos(new BlockPos(20, 0, fusion ? -1152 : -640)).atY(level.getSeaLevel() - 1);
        int core = (int) CraterProfile.coreRadius(fusion, 1);
        int[] radii = {4, 25, core - 6, core + 8, preset.ring};
        int[] heights = {55, 63, 70, 70, 70};
        fill(level, bed.offset(-18, -50, -20), bed.offset(preset.ring + 18, 0, 20), Blocks.STONE);
        // Fusion hits the exposed face of a spire in the ignition cell itself.
        if (fusion) fill(level, bed.above(), bed.above(71), Blocks.RED_TERRACOTTA);
        // This crest and its masonry cap extend far above the strong sphere.
        var summit = bed.offset(core - 2, 0, -10).atY(level.getMaxBuildHeight() - 8);
        fill(level, summit.atY(bed.getY() + 1), summit, Blocks.TERRACOTTA);
        fill(level, summit.above(), summit.above(3), Blocks.STONE_BRICKS);
        set(level, summit.above(7), Blocks.GLASS);
        for (int i = 0; i < radii.length; i++) {
            var foot = bed.east(radii[i]);
            int width = i == 2 ? 3 : 1;
            fill(level, foot.offset(-width, 1, -width), foot.offset(width, heights[i], width), Blocks.ORANGE_TERRACOTTA);
            fill(level, foot.offset(-width, heights[i] + 1, -width),
                    foot.offset(width, heights[i] + 1, width), Blocks.YELLOW_TERRACOTTA);
        }
        detonate(test, preset, bed.above());

        if (fusion) {
            int centerFloor = level.getHeight(Heightmap.Types.WORLD_SURFACE, bed.getX(), bed.getZ()) - 1;
            test.assertTrue(centerFloor == bed.getY() - 46, "exposed center spire left its floor at " + centerFloor);
        }
        test.assertTrue(level.getBlockState(summit).is(Blocks.TERRACOTTA), "out-of-range crest survived");
        for (int dy = 1; dy <= 3; dy++)
            test.assertTrue(level.getBlockState(summit.above(dy)).is(Blocks.STONE_BRICKS),
                    "out-of-range cap survived at " + summit.above(dy));
        test.assertTrue(level.getBlockState(summit.above(7)).is(Blocks.GLASS),
                "detached platform above the structure window at " + summit.above(7));
        for (int i = 0; i < 3; i++) {
            int width = i == 2 ? 3 : 1;
            var foot = bed.east(radii[i]);
            for (int x = -width; x <= width; x++) {
                int flat = level.getHeight(Heightmap.Types.WORLD_SURFACE, foot.getX() + x, foot.getZ() + width + 1) - 1;
                test.assertTrue(flat <= bed.getY() - 8, "flat control missed the bowl at r=" + radii[i]);
                for (int z = -width; z <= width; z++) {
                    var probe = foot.offset(x, 0, z);
                    int floor = level.getHeight(Heightmap.Types.WORLD_SURFACE, probe.getX(), probe.getZ()) - 1;
                    test.assertTrue(Math.abs(floor - flat) <= 1 && level.getBlockState(probe.atY(floor)).is(Blocks.STONE),
                            "pillar floor " + floor + " beside bowl floor " + flat + " at " + probe);
                    for (int y = floor + 1; y <= bed.getY() + heights[i] + 1; y++)
                        test.assertTrue(level.isEmptyBlock(probe.atY(y)), "residual pillar at " + probe.atY(y));
                }
            }
        }
        int near = level.getHeight(Heightmap.Types.WORLD_SURFACE, bed.getX() + radii[3], bed.getZ()) - 1;
        int far = level.getHeight(Heightmap.Types.WORLD_SURFACE, bed.getX() + radii[4], bed.getZ()) - 1;
        test.assertTrue(near <= bed.getY() && far == bed.getY() + 71,
                "70-block crests should retreat gradually outside the core, remaining heights "
                        + (near - bed.getY()) + " / " + (far - bed.getY()));
        test.succeed();
    }

    @GameTest(template = ARENA, skyAccess = true, batch = "high_nuclear_airburst")
    public static void seventyBlockDryAirburstPreservesGround(GameTestHelper test) {
        var level = test.getLevel();
        var bed = test.absolutePos(new BlockPos(40, 0, -1664)).atY(level.getSeaLevel() - 1);
        var from = bed.offset(-12, -5, -12);
        var to = bed.offset(12, 0, 12);
        fill(level, from, to, Blocks.TERRACOTTA);
        for (var preset : List.of(FISSION, FUSION)) {
            detonate(test, preset, bed.above(71));
            for (var pos : BlockPos.betweenClosed(from, to))
                test.assertTrue(level.getBlockState(pos).is(Blocks.TERRACOTTA), preset + " airburst cut ground at " + pos);
        }
        test.succeed();
    }

    @GameTest(template = ARENA, skyAccess = true, batch = "airburst_forest_delay")
    public static void fissionAirburstReachesForestAfterMach(GameTestHelper test) {
        var level = test.getLevel();
        var bed = test.absolutePos(new BlockPos(3, 24, 8));
        var center = Vec3.atBottomCenterOf(bed.above(81));
        fill(level, bed.offset(-6, 0, -6), bed.offset(124, 0, 6), Blocks.DIRT);
        fill(level, bed.above(), bed.above(4), Blocks.OAK_LOG);
        // The upper leaf shades this persistent leaf from the flash. Only the Mach front can strip it at tick 3.
        var shadedLeaf = bed.above(5);
        leaves(level, shadedLeaf);
        leaves(level, shadedLeaf.above());
        var island = bed.west().above(80);
        set(level, island, Blocks.OAK_LOG);

        var transition = new ArrayList<BlockPos>();
        for (int x = 92; x <= 122; x += 2) {
            var root = bed.east(x).above();
            fill(level, root, root.above(7), Blocks.OAK_LOG);
            leaves(level, root.above(8));
            transition.add(root);
        }
        // GameTestServer randomizes the world origin. The same relative tree can land in a spared patch.
        double fragileRange = StrikeWaveMath.Variation.sample(FISSION, new SplittableRandom(1)).fragileRange(FISSION, 1);
        var outerTrees = new ArrayList<BlockPos>();
        boolean reachedPatch = false;
        for (int z = 61; z >= -115 && !reachedPatch; z -= 4) {
            int x = (int) Math.round(Math.sqrt(116 * 116 + 61 * 61 - z * z));
            var root = bed.offset(x, 1, z);
            set(level, root.below(), Blocks.DIRT);
            fill(level, root, root.above(7), Blocks.BIRCH_LOG);
            leaves(level, root.above(8));
            outerTrees.add(root);
            reachedPatch = expectedMachContact(root.above(8), center, fragileRange, 1);
        }
        test.assertTrue(reachedPatch, "missing positive outer-fringe control");

        var observer = new StrikeDestructionGameTests.ParticleObserver(level);
        observer.moveTo(center);
        long emission = level.getGameTime();
        var blast = new NuclearDestruction(level, center, FISSION, null, null, emission, 1, 1);
        observer.observe(() -> blast.impact(4096));
        test.onEachTick(() -> {
            int age = (int) (level.getGameTime() - emission);
            try {
                observer.packets.clear();
                observer.observe(() -> {
                    blast.clock(4096);
                    while (blast.ready(age)) blast.advance(4096, 16384);
                    blast.craterFront();
                });
                if (age == 0) test.assertTrue(level.getBlockState(island).is(Blocks.OAK_LOG), "early island hit");
                if (age == 1) test.assertTrue(level.isEmptyBlock(island), "nearby island missed tick 1");
                if (age == 2) test.assertTrue(level.getBlockState(shadedLeaf).is(Blocks.OAK_LEAVES), "early leaf loss");
                if (age == 3 || age == 4) test.assertTrue(level.isEmptyBlock(shadedLeaf), "Mach front missed the canopy");
                boolean groundBurst = observer.packets.stream().anyMatch(packet ->
                        packet instanceof ClientboundLevelParticlesPacket p && p.getY() < center.y - 16);
                if (age < 7) {
                    for (int h = 1; h <= 4; h++)
                        test.assertTrue(level.getBlockState(bed.above(h)).is(Blocks.OAK_LOG), "early log loss at tick " + age);
                    test.assertTrue(!groundBurst, "early ground particle at tick " + age);
                }
                if (age == 7) {
                    for (int h = 1; h <= 4; h++)
                        test.assertTrue(level.isEmptyBlock(bed.above(h)), "sustained front missed log at height " + h);
                    test.assertTrue(groundBurst, "no ground particles on tick 7");
                }
                if (!blast.finished()) return;
                int stumps = 0;
                for (var root : transition) {
                    int standing = 0;
                    while (standing < 8 && level.getBlockState(root.above(standing)).is(Blocks.OAK_LOG)) standing++;
                    for (int h = standing; h <= 8; h++)
                        test.assertTrue(level.isEmptyBlock(root.above(h)), "floating log or surviving crown at " + root);
                    if (standing > 0 && standing < 8) stumps++;
                }
                test.assertTrue(level.isEmptyBlock(transition.getFirst()) && stumps > 0
                        && level.getBlockState(transition.getLast()).is(Blocks.OAK_LOG), "missing timber transition");
                for (var root : outerTrees) {
                    for (int h = 0; h < 8; h++)
                        test.assertTrue(level.getBlockState(root.above(h)).is(Blocks.BIRCH_LOG), "outer trunk damaged");
                    var crown = root.above(8);
                    test.assertTrue(level.isEmptyBlock(crown) == expectedMachContact(crown, center, fragileRange, 1),
                            "outer canopy disagrees with the seeded patch at " + crown);
                }
            } catch (RuntimeException | Error failure) {
                blast.close();
                throw failure;
            }
            blast.close();
            test.succeed();
        });
    }

    @GameTest(template = ARENA, skyAccess = true, batch = "mach_quadrants")
    public static void machCanopyAdvancesInFourQuadrants(GameTestHelper test) {
        var level = test.getLevel();
        var bed = test.absolutePos(new BlockPos(48, 32, 36));
        set(level, bed, Blocks.DIRT);
        var center = Vec3.atCenterOf(bed.above(25));
        double range = 64;
        var explosion = new Explosion(level, null, center.x, center.y, center.z, 12, false, Explosion.BlockInteraction.DESTROY);
        var blocks = new BlastBlocks(level, explosion, new SplittableRandom(74), 0, 0);
        var markers = new BlockPos[4][7];
        var sides = List.of(Direction.EAST, Direction.SOUTH, Direction.WEST, Direction.NORTH);
        for (int side = 0; side < sides.size(); side++) {
            for (int i = 0; i < 7; i++) {
                markers[side][i] = bed.above().relative(sides.get(side), 8 + 4 * i);
                leaves(level, markers[side][i]);
            }
        }
        // A taller target shares both a tile and a column with lower leaves.
        var tower = markers[0][0].above(20);
        leaves(level, tower);
        var glass = bed.offset(3, 25, 2);
        set(level, glass, Blocks.GLASS);
        set(level, glass.above(), Blocks.RAIL);
        var connected = bed.offset(4, 25, -1);
        for (int h = 0; h <= 15; h++) leaves(level, connected.above(h));
        try (var view = new IgnitionTerrain(blocks, center, 100); var drops = blocks.limitDrops()) {
            var high = new NuclearMachWave(view, Vec3.atBottomCenterOf(bed.above(65)), range, 74);
            test.assertTrue(high.finished() && !high.ready(range) && high.advance(range, 1, 19).probes() == 0,
                    "at the altitude cutoff the Mach sweep should have no ground work");

            var wind = new NuclearMachWave(view, center, range, 74);
            while (wind.ready(12)) wind.advance(12, 1, 19);
            test.assertTrue(level.isEmptyBlock(tower) && level.getBlockState(markers[0][0]).is(Blocks.OAK_LEAVES),
                    "the high leaf and the lower leaf must have separate spherical arrivals");

            test.assertTrue(level.isEmptyBlock(glass) && level.isEmptyBlock(glass.above()),
                    "the surviving rail must receive the support removal");
            test.assertTrue(level.isEmptyBlock(connected) && level.getBlockState(connected.above(15)).is(Blocks.OAK_LEAVES),
                    "a connected crown must wait for the expanding sphere");
            // At radius 37 the lower surface is intersected at sqrt(37² - 24²), between r=28 and r=32.
            int cleared = 0;
            while (wind.ready(37)) {
                var work = wind.advance(37, 1, 19);
                test.assertTrue(work.edits() <= 1 && work.probes() <= 19, "Mach work exceeded its quantum");
                if (work.edits() == 0) continue;
                int min = 7, max = 0;
                cleared = 0;
                for (var spoke : markers) {
                    int count = 0;
                    for (var leaf : spoke) if (level.isEmptyBlock(leaf)) count++;
                    test.assertTrue(!level.isEmptyBlock(spoke[6]), "leaf outside the current sphere was hit");
                    min = Math.min(min, count);
                    max = Math.max(max, count);
                    cleared += count;
                }
                test.assertTrue(max - min <= 1, "uneven Mach front after " + cleared + " leaves: " + min + ".." + max);
            }
            test.assertTrue(level.isEmptyBlock(connected.above(15)), "the deferred crown must resume");
            test.assertTrue(cleared == 24, "expected six reached leaves per direction, got " + cleared);
        }
        test.succeed();
    }

    @GameTest(template = ARENA, skyAccess = true, batch = "high_fusion_shore")
    public static void highFusionLeavesShoreAndEntitiesIntact(GameTestHelper test) {
        var level = test.getLevel();
        double windRange = StrikeWaveMath.Variation.sample(FUSION, new SplittableRandom(880)).fragileRange(FUSION, 1);
        int altitude = (int) Math.ceil(windRange) + 8;
        var sea = test.absolutePos(new BlockPos(48, 0, 36))
                .atY(Math.min(level.getSeaLevel() - 1, level.getMaxBuildHeight() - altitude - 4));
        var from = sea.offset(-16, -24, -16);
        var to = sea.offset(16, 5, 16);
        fill(level, from, sea.offset(16, -24, 16), Blocks.STONE);
        fill(level, sea.offset(-16, -23, -16), sea.offset(-1, 0, 16), Blocks.WATER);
        fill(level, sea.offset(0, -23, -16), sea.offset(16, 0, 16), Blocks.DIRT);
        fill(level, sea.offset(-6, 2, 4), sea.offset(6, 2, 5), Blocks.OAK_SLAB);
        fill(level, sea.offset(5, 1, -4), sea.offset(9, 3, -4), Blocks.GLASS);
        fill(level, sea.offset(3, 1, 8), sea.offset(3, 3, 8), Blocks.OAK_LOG);
        for (var p : BlockPos.betweenClosed(sea.offset(2, 4, 7), sea.offset(4, 5, 9))) leaves(level, p);
        var before = BlockPos.betweenClosedStream(from, to).map(level::getBlockState).toList();
        var center = Vec3.atBottomCenterOf(sea.above(altitude));
        var airborne = BlockPos.containing(center).offset(8, 2, 0);
        set(level, airborne, Blocks.OAK_PLANKS);
        var target = cow(level, sea.east(4).above());
        var observer = new StrikeDestructionGameTests.ParticleObserver(level);
        observer.moveTo(center);
        var blast = new NuclearDestruction(level, center, FUSION, null, null, level.getGameTime() - 500, 880, 1);
        try {
            observer.observe(() -> {
                blast.impact(4096);
                while (!blast.carved(false)) blast.carve(4096, 16384);
                blast.craterFront();
                while (blast.ready(500)) blast.advance(4096, 16384);
            });
            test.assertTrue(blast.finished() && level.isEmptyBlock(airborne), "in-range airborne control");
            int i = 0;
            for (var p : BlockPos.betweenClosed(from, to))
                if (level.getBlockState(p) != before.get(i++)) test.fail("out-of-range airburst changed " + p);
            test.assertTrue(target.getHealth() == 200 && target.getDeltaMovement().equals(Vec3.ZERO)
                    && !target.isOnFire(), "out-of-range airburst reached shore entity");
            var packets = observer.packets.stream().filter(ClientboundLevelParticlesPacket.class::isInstance)
                    .map(ClientboundLevelParticlesPacket.class::cast).toList();
            test.assertTrue(!packets.isEmpty() && packets.stream().noneMatch(p -> p.getY() < center.y - 10),
                    "front particles projected onto distant shore");
        } finally {
            target.discard();
            blast.close();
        }
        test.succeed();
    }

    @GameTest(template = ARENA, skyAccess = true, batch = "airburst_85")
    public static void fusionAboveOceanSplitsCoreAtBlockCenters(GameTestHelper test) {
        var level = test.getLevel();
        var sea = test.absolutePos(new BlockPos(60, 0, 36)).atY(level.getSeaLevel() - 1);
        var from = sea.offset(-16, -23, -16);
        var to = sea.offset(16, 0, 16);
        fill(level, from.below(), to.atY(from.getY() - 1), Blocks.STONE);
        fill(level, from, to, Blocks.WATER);
        var center = Vec3.atBottomCenterOf(sea.above(86));
        // These continuous source-water runs cross the lower sphere at different heights.
        for (int dx : new int[]{0, 15}) fill(level, sea.east(dx).above(), sea.east(dx).above(18), Blocks.WATER);
        var blast = new NuclearDestruction(level, center, FUSION, null, null, level.getGameTime() - 500, 880, 1);
        try {
            blast.impact(4096);
            var target = new DamageRecordingCow(level, sea.offset(-7, 1, -7)); // After the thermal flash and fast shell.
            try {
                double range = StrikeWaveMath.Variation.sample(FUSION, new SplittableRandom(880))
                        .groundRing(FUSION, 1) * CraterProfile.RANGE_PER_RING;
                double expected = StrikeWaveMath.sustainedPower(target.getBoundingBox().getCenter().distanceTo(center) / range);
                while (blast.ready(500)) blast.advance(4096, 16384);
                test.assertTrue(blast.finished() && Math.abs(target.received - 2400 * expected) < .01,
                        "85-block sustained damage at the sea surface: " + target.received);
            } finally {
                target.discard();
            }
            for (var p : BlockPos.betweenClosed(from, to))
                if (!level.getFluidState(p).isSource()) test.fail("lost ocean source at " + p);
            for (int dx : new int[]{0, 15}) for (int y = 1; y <= 18; y++) {
                var p = sea.offset(dx, y, 0);
                boolean inside = p.distToCenterSqr(center) <= 76 * 76;
                test.assertTrue(inside ? level.isEmptyBlock(p) : level.getFluidState(p).isSource(),
                        "incorrect core boundary at " + p);
            }
        } finally {
            blast.close();
        }
        detonate(test, FUSION, sea.above());
        test.assertTrue(level.isEmptyBlock(sea) && level.isEmptyBlock(sea.below(20)),
                "sea-level fusion failed to vaporize its core water");
        test.succeed();
    }

    private static void detonate(GameTestHelper test, StrikeImpactVfxPreset preset, BlockPos ignition) {
        var level = test.getLevel();
        var blast = new NuclearDestruction(level, Vec3.atBottomCenterOf(ignition), preset, null, null,
                level.getGameTime() - 500, 880, 1);
        try {
            blast.impact(4096);
            while (blast.ready(500)) blast.advance(4096, 16384);
            test.assertTrue(blast.finished(), preset + " did not finish");
        } finally {
            blast.close();
        }
    }

    @GameTest(template = ARENA, skyAccess = true, batch = "surface_replay_server")
    public static void sendsCommittedSurfaceAfterChunk(GameTestHelper test) {
        var level = test.getLevel();
        var p = test.absolutePos(new BlockPos(53, 18, 34));
        set(level, p, Blocks.STONE_SLAB);
        var fx = new ClientboundStratagemImpactFxPacket(
                p.getX() + .5,
                p.getY() + .5,
                p.getZ() + .5,
                1,
                FISSION,
                level.getGameTime(),
                459,
                1,
                BlastSurfaces.nextId(), 0);
        var sync = new BlastSurfaces(level, fx);
        sync.commit(p.getX(), p.getZ(), p.getY(), 80);
        sync.commit(p.getX(), p.getZ(), p.getY(), 170);
        var payloads = replayImpactAt(level, p);
        test.assertTrue(payloads.contains(fx), "late tracking client received original emission");
        test.assertTrue(
                payloads.stream()
                        .anyMatch(v -> v instanceof BlastSurfacePacket packet
                                && packet.blastId() == fx.blastId()
                                && packet.revision() == 2
                                && packet.anchors().getFirst().y() == p.getY() + .5
                                && packet.anchors().getFirst().progress() == 170),
                "late replay contained latest revision and half-slab contact");
        test.succeed();
    }

    public static List<CustomPacketPayload> replayImpactAt(ServerLevel level, BlockPos p) {
        var player = new StrikeDestructionGameTests.ParticleObserver(level);
        player.moveTo(Vec3.atCenterOf(p));
        var sent = new net.neoforged.neoforge.event.level.ChunkWatchEvent.Sent(player, level.getChunkAt(p), level);
        BlastSurfaces.sent(sent);
        return player.packets.stream()
                .filter(ClientboundCustomPayloadPacket.class::isInstance)
                .map(ClientboundCustomPayloadPacket.class::cast)
                .map(ClientboundCustomPayloadPacket::payload)
                .toList();
    }

    @GameTest(template = ARENA, skyAccess = true, batch = "nuclear_geology")
    public static void continuousGeologyAndBuriedRoof(GameTestHelper test) {
        var level = test.getLevel();
        var p = test.absolutePos(new BlockPos(52, 24, 35));
        for (var block :
                List.of(Blocks.TERRACOTTA, Blocks.ORANGE_TERRACOTTA, Blocks.WHITE_TERRACOTTA, Blocks.BLUE_TERRACOTTA)) {
            var original = block.defaultBlockState();
            test.assertTrue(NuclearSurface.finish(original, p, 0) == block, "cold stratum retained");
            test.assertTrue(
                    NuclearSurface.finish(original, p, .44) == Blocks.BROWN_TERRACOTTA,
                    "warm darkening belongs to original geology");
            test.assertTrue(NuclearSurface.finish(original, p, .65) == Blocks.GRAY_TERRACOTTA, "sintered stratum");
        }
        test.assertTrue(
                NuclearSurface.finish(Blocks.SAND.defaultBlockState(), p, .3) == Blocks.SMOOTH_SANDSTONE
                        && NuclearSurface.finish(Blocks.RED_SAND.defaultBlockState(), p, .3)
                                == Blocks.SMOOTH_RED_SANDSTONE,
                "warm beach and red desert retain separate tones");
        int changes = 0;
        Block previous = null;
        for (int i = 0; i < 64; i++) {
            var color = NuclearSurface.finish(Blocks.RED_SAND.defaultBlockState(), p.east(i), .55);
            if (previous != null && color != previous) changes++;
            previous = color;
        }
        test.assertTrue(changes < 16, "vitrification forms contiguous mineral patches");
        fill(level, p.offset(-16, -12, -16), p.offset(16, 14, 16), Blocks.STONE);
        var center = Vec3.atCenterOf(p);
        var roof = p.above(14);
        set(level, roof.above(), Blocks.SNOW_BLOCK);
        set(level, roof.east(16).above(), Blocks.GLASS);
        var blast = new NuclearDestruction(level, center, FISSION, null, null, level.getGameTime() - 500, 312, .25);
        try {
            blast.impact(0);
            while (blast.ready(500)) blast.advance(64, 256);
            test.assertTrue(blast.finished(), "contained strike drained");
        } finally {
            blast.close();
        }
        test.assertTrue(
                level.isEmptyBlock(p)
                        && level.isEmptyBlock(p.above(7)) && level.isEmptyBlock(p.below(7))
                        && !level.isEmptyBlock(p.above(8)) && !level.isEmptyBlock(p.below(8)),
                "quarter-scale cavern reached both poles at seven blocks");
        test.assertTrue(level.isEmptyBlock(p.east(9).above(3)) && level.isEmptyBlock(p.east(9).below(3))
                        && !level.isEmptyBlock(p.east(9).above(5)) && !level.isEmptyBlock(p.east(9).below(5)),
                "cavern curved inward above and below the equator");
        for (int z = -14; z <= 14; z++) for (int x = -14; x <= 14; x++) {
            if (x * x + z * z >= 10.5 * 10.5)
                test.assertTrue(!level.isEmptyBlock(p.offset(x, 0, z)), "equatorial flange at " + x + ", " + z);
        }
        test.assertTrue(level.getBlockState(roof).is(Blocks.STONE), "supported roof intact at +14");
        test.assertTrue(level.getBlockState(roof.above()).is(Blocks.SNOW_BLOCK)
                        && level.getBlockState(roof.east(16).above()).is(Blocks.GLASS),
                "contained flash and Mach wave left the surface intact");
        test.succeed();
    }

    @GameTest(template = ARENA, skyAccess = true, batch = "shallow_hellbomb")
    public static void shallowHellbombBreaksOutThroughFourBlocks(GameTestHelper test) {
        var level = test.getLevel();
        // The distant witnesses extend beyond the template. Keep them above neighboring test
        // platforms so the planner samples the soil and timber as the original surface.
        var bed = test.absolutePos(new BlockPos(52, 0, 35)).atY(level.getMaxBuildHeight() - 32);
        var center = Vec3.atBottomCenterOf(bed.below(3));
        long seed = 721;
        var variation = StrikeWaveMath.Variation.sample(FISSION, new SplittableRandom(seed));
        var flat = new CraterProfile(false, 1, variation.groundRing(FISSION, 1), 100, seed);
        fill(level, bed.offset(-4, -40, -4), bed.offset(4, 0, 4), Blocks.STONE);
        var shoulder = bed.east((int) flat.core + 8);
        fill(level, shoulder.offset(-2, -14, -2), shoulder.offset(2, 0, 2), Blocks.STONE);
        var soil = bed.east((int) Math.ceil(flat.strongRange) + 1);
        fill(level, soil.offset(-2, -3, -2), soil.offset(2, 0, 2), Blocks.DIRT);
        set(level, soil.below(2), Blocks.STONE);
        var timber = bed.east((int) (flat.strongRange + .3 * (flat.timberRange - flat.strongRange))).above();
        set(level, timber.below(), Blocks.DIRT);
        fill(level, timber, timber.above(3), Blocks.OAK_LOG);

        // Beyond both the sustained and thermal ranges, only the Mach front can break glass.
        int radius = (int) Math.ceil(flat.range) + 2;
        var glass = bed.east(radius).above();
        var shadow = bed.west(radius).above();
        var vent = Vec3.atBottomCenterOf(bed.above());
        double wind = variation.fragileRange(FISSION, 1) * flat.breakoutAt(4);
        while (!expectedMachContact(glass, vent, wind, seed) || !expectedMachContact(shadow, vent, wind, seed)) {
            glass = glass.south();
            shadow = shadow.south();
            test.assertTrue(glass.getZ() - bed.getZ() < 32, "fixture needs two in-range Mach patches");
        }
        // Both ray corridors, including the sparse outer targets, must be in loaded chunks.
        for (int cx = (shadow.getX() - 1) >> 4; cx <= (glass.getX() + 1) >> 4; cx++)
            for (int cz = (bed.getZ() - 4) >> 4; cz <= (glass.getZ() + 4) >> 4; cz++)
                level.getChunk(cx, cz);
        set(level, glass, Blocks.GLASS);
        set(level, shadow, Blocks.GLASS);
        fill(level, bed.offset(-6, 1, -2), bed.offset(-6, 6, 3), Blocks.BEDROCK);
        test.assertTrue(level.getHeight(Heightmap.Types.WORLD_SURFACE, soil.getX(), soil.getZ()) == soil.getY() + 1
                        && level.getBlockState(soil).is(Blocks.DIRT) && level.getBlockState(soil.below(2)).is(Blocks.STONE),
                "initial soil fixture at " + soil + ": " + level.getBlockState(soil) + " / " + level.getBlockState(soil.below(2)));
        var open = cow(level, bed.east(10).above());
        var shaded = cow(level, bed.west(10).above());
        boolean shielding = ModConfigs.ENTITY_DAMAGE_SHIELDING.get();
        try {
            ModConfigs.ENTITY_DAMAGE_SHIELDING.set(true);
            var blast = new NuclearDestruction(level, center, FISSION, null, null, level.getGameTime() - 500, seed, 1);
            try {
                blast.impact(0);
                test.assertTrue(open.isOnFire() && !shaded.isOnFire(), "vented prompt flash respected the bedrock wall");
                while (blast.ready(500)) blast.advance(512, 4096);
                test.assertTrue(blast.finished(), "shallow strike drained");
            } finally {
                blast.close();
            }
        } finally {
            ModConfigs.ENTITY_DAMAGE_SHIELDING.set(shielding);
        }
        for (int i = 0; i < 37; i++)
            test.assertTrue(level.isEmptyBlock(bed.below(i)), "cap or bowl obstruction at depth " + i);
        test.assertTrue(level.isEmptyBlock(shoulder.below(4)), "rock shoulder cleared beyond the core");
        test.assertTrue(level.isEmptyBlock(soil) && level.getBlockState(soil.below(2)).is(Blocks.STONE),
                "outer soil at " + soil + " over substrate: " + level.getBlockState(soil) + " / " + level.getBlockState(soil.below(2)));
        test.assertTrue(level.isEmptyBlock(timber) && level.isEmptyBlock(timber.above(3)), "outer timber at " + timber + ": " + level.getBlockState(timber) + " / " + level.getBlockState(timber.above(3)));
        test.assertTrue(level.isEmptyBlock(glass) && level.getBlockState(shadow).is(Blocks.GLASS),
                "outer Mach sweep reached exposed glass and respected the bedrock wall");
        test.succeed();
    }

    @GameTest(template = ARENA, skyAccess = true, batch = "outer_sand_mach")
    public static void intactDesertWithFragileCover(GameTestHelper test) {
        forestBands(test, FUSION);
    }

    @GameTest(template = ARENA, skyAccess = true, batch = "river_bed_fission")
    public static void shallowRiverBedFission(GameTestHelper test) {
        submergedCrater(test, false, 6, 0);
    }

    @GameTest(template = ARENA, skyAccess = true, batch = "ocean_bed_fusion")
    public static void deepOceanBedFusion(GameTestHelper test) {
        submergedCrater(test, true, 18, 0);
    }

    @GameTest(template = ARENA, skyAccess = true, batch = "ocean_surface_fission")
    public static void deepOceanSurfaceFission(GameTestHelper test) {
        submergedCrater(test, false, 30, 30);
    }

    @GameTest(template = ARENA, skyAccess = true, batch = "ocean_midwater_fusion")
    public static void suspendedOceanFusion(GameTestHelper test) {
        submergedCrater(test, true, 18, 9);
    }

    private static void submergedCrater(GameTestHelper test, boolean fusion, int depth, int fuzeHeight) {
        var level = test.getLevel();
        var bed = test.absolutePos(new BlockPos(54, 36, 36));
        fill(level, bed.offset(-18, -32, -14), bed.offset(24, 0, 14), Blocks.STONE);
        // A rising bank with a wooden building above the waterline, plus a submerged deck.
        for (int x = -18; x <= 24; x++) {
            int bank = Math.min(depth, Math.max(0, (x - 12) * 3));
            if (bank > 0) fill(level, bed.offset(x, 1, -14), bed.offset(x, bank, 14), Blocks.STONE);
            if (bank < depth) fill(level, bed.offset(x, bank + 1, -14), bed.offset(x, depth, 14), Blocks.WATER);
        }
        fill(level, bed.offset(22, depth + 1, -2), bed.offset(24, depth + 4, 2), Blocks.OAK_PLANKS);
        var deck = bed.west(10).above(3);
        level.setBlock(deck, Blocks.OAK_SLAB.defaultBlockState().setValue(BlockStateProperties.WATERLOGGED, true), FLAGS);
        var center = Vec3.atBottomCenterOf(bed.above(1 + fuzeHeight));
        var ctx = new Explosion(level, null, center.x, center.y, center.z, 32, false, Explosion.BlockInteraction.DESTROY);
        var blocks = new BlastBlocks(level, ctx, new SplittableRandom(810), 0, 0);
        blocks.waterBudgetRemaining = 0; // Zero wake capacity must still permit the entire wet excavation.
        try (var view = new IgnitionTerrain(blocks, center, 170); var drops = blocks.limitDrops()) {
            var crater = crater(view, center, fusion, 1, 810);
            while (!crater.carved()) crater.advance(500, 512, 2048);
        }
        for (var p : List.of(bed, bed.east(8), bed.west(8), bed.north(8), bed.south(8))) {
            for (int y = 0; y < 16; y++)
                test.assertTrue(level.getBlockState(p.below(y)).getCollisionShape(level, p.below(y)).isEmpty(),
                        "continuous excavation below original bed at " + p.below(y));
        }
        for (int y = -2; y <= depth; y++)
            test.assertTrue(level.isEmptyBlock(bed.above(y)), "air from original waterline through excavated bed");
        test.assertTrue(level.isEmptyBlock(deck), "waterlogged deck and resident fluid vaporized");
        test.assertTrue(level.isEmptyBlock(bed.offset(23, depth + 3, 0)), "bank building damaged");
        test.assertTrue(level.isEmptyBlock(bed.offset(16, Math.min(12, depth) - 2, 0)), "bank face cut back");
        test.succeed();
    }

    @GameTest(template = ARENA, skyAccess = true, batch = "ocean_shadows")
    public static void submergedHardCover(GameTestHelper test) {
        var level = test.getLevel();
        var bed = test.absolutePos(new BlockPos(55, 26, 35));
        fill(level, bed.offset(-18, -12, -14), bed.offset(18, 0, 14), Blocks.STONE);
        fill(level, bed.offset(-18, 1, -14), bed.offset(18, 12, 14), Blocks.WATER);
        fill(level, bed.offset(-6, -7, -3), bed.offset(-6, 8, 3), Blocks.BEDROCK);
        fill(level, bed.offset(6, -7, -3), bed.offset(6, 8, 3), Blocks.BEDROCK);
        var barrier = bed.north(6).above(4);
        level.setBlock(barrier, Blocks.BARRIER.defaultBlockState().setValue(BlockStateProperties.WATERLOGGED, true), FLAGS);
        var modPanel = bed.offset(4, 4, 4);
        var iron = net.minecraft.core.registries.BuiltInRegistries.BLOCK.get(
                net.minecraft.resources.ResourceLocation.parse("create:industrial_iron_block"));
        set(level, modPanel, iron);
        var center = Vec3.atCenterOf(bed.above(4));
        var ctx = new Explosion(level, null, center.x, center.y, center.z, 32, false, Explosion.BlockInteraction.DESTROY);
        var blocks = new BlastBlocks(level, ctx, new SplittableRandom(203), 0, 0);
        try (var view = new IgnitionTerrain(blocks, center, 90); var drops = blocks.limitDrops()) {
            test.assertTrue(!view.rays.reaches(barrier.north(4), 100), "waterlogged hard collision casts a shadow");
            test.assertTrue(view.rays.reaches(modPanel.offset(4, 0, 4), 100), "ordinary submerged mod block transmits");
            var open = bed.south(12).above(4);
            test.assertTrue(view.rays.reaches(open, .70) && !view.rays.reaches(open, .68),
                    "11.5 blocks of open water in a mixed section cost 0.69");
            var crater = crater(view, center, false, .5, 203);
            while (!crater.carved()) crater.advance(500, 512, 2048);
        }
        test.assertTrue(level.isEmptyBlock(modPanel) && level.getBlockState(barrier).is(Blocks.BARRIER)
                && level.getBlockState(barrier).getValue(BlockStateProperties.WATERLOGGED)
                && level.getBlockState(bed.east(6)).is(Blocks.BEDROCK)
                && level.getBlockState(bed.west(6)).is(Blocks.BEDROCK), "underwater panels survive");
        for (int x : new int[]{-10, 10}) {
            test.assertTrue(level.isEmptyBlock(bed.offset(x, -2, 0)), "bed behind immune core panel cleared");
            var beside = bed.offset(x, -2, 10);
            test.assertTrue(level.getBlockState(beside).getCollisionShape(level, beside).isEmpty(), "unshielded bed beside panel");
        }
        test.succeed();
    }

    @GameTest(template = ARENA, skyAccess = true, batch = "ocean_entity_waves")
    public static void underwaterFlashMachAndSustainedContact(GameTestHelper test) {
        var level = test.getLevel();
        var bed = test.absolutePos(new BlockPos(55, 25, 35));
        fill(level, bed.offset(-12, -10, -10), bed.offset(12, 0, 10), Blocks.STONE);
        fill(level, bed.offset(-12, 1, -10), bed.offset(12, 12, 10), Blocks.WATER);
        var center = Vec3.atCenterOf(bed.above(4));
        var target = bed.east(8).above(4);
        var first = new DamageRecordingCow(level, target);
        var blast = new NuclearDestruction(level, center, FISSION, null, null, level.getGameTime(), 721, .5);
        blast.impact(3000);
        float afterFlash = first.received;
        test.assertTrue(afterFlash > 0, "prompt visibility through water");
        test.runAfterDelay(1, () -> {
            blast.clock(3000);
            test.assertTrue(first.received > afterFlash + 50 && first.getDeltaMovement().x > 1,
                    "underwater fast shock dealt damage and impulse");
            first.discard();
        });
        test.runAfterDelay(15, () -> {
            try {
                blast.clock(3000);
                var late = new DamageRecordingCow(level, target);
                while (blast.coreReady()) blast.carve(256, 1024);
                test.assertTrue(late.received > 25 && late.getDeltaMovement().x > 1,
                        "underwater entity hit by sustained contact after fast shell passed");
                late.discard();
            } finally {
                blast.close();
            }
            test.succeed();
        });
    }

    @GameTest(template = ARENA, skyAccess = true, batch = "nuclear_water_wakeup")
    public static void defaultCraterWakesTrappedWater(GameTestHelper test) {
        var level = test.getLevel();
        var p = test.absolutePos(new BlockPos(52, 26, 36));
        fill(level, p.offset(-18, -12, -18), p.offset(18, 0, 18), Blocks.STONE);
        var water = p.east(15); // Immediately outside the 14-block test core.
        set(level, water, Blocks.WATER);
        set(level, water.below(), Blocks.BEDROCK);
        test.runAfterDelay(12, () -> {
            var fluid = net.minecraft.world.level.material.Fluids.WATER;
            test.assertTrue(!ModConfigs.ALTER_BLOCK_MATERIALS.get() && !level.getFluidTicks().hasScheduledTick(water, fluid),
                    "still water enclosed before strike");
            var blast = new NuclearDestruction(level, Vec3.atBottomCenterOf(p.above()), FISSION, null, null,
                    level.getGameTime() - 500, 412, .25);
            try {
                blast.impact(3000);
                while (blast.ready(500)) blast.advance(64, 512);
            } finally {
                blast.close();
            }
            test.assertTrue(level.isEmptyBlock(water.west()) && level.getFluidTicks().hasScheduledTick(water, fluid),
                    "newly exposed water rescheduled with material changes disabled");
        });
        test.runAfterDelay(20, () -> {
            test.assertTrue(!level.getFluidState(water.west()).isEmpty(), "water flowed onto newly exposed floor");
            test.succeed();
        });
    }

    @GameTest(template = ARENA, skyAccess = true, batch = "material_config")
    public static void materialConfigControlsBothHeatSources(GameTestHelper test) {
        var level = test.getLevel();
        var p = test.absolutePos(new BlockPos(60, 28, 36));
        var strata = List.of(Blocks.SAND, Blocks.RED_SAND, Blocks.WHITE_TERRACOTTA, Blocks.STONE, Blocks.DIRT);
        boolean previous = ModConfigs.ALTER_BLOCK_MATERIALS.get();
        test.assertTrue(!previous && !ModConfigs.ALTER_BLOCK_MATERIALS.getDefault(), "fresh server preserves materials");
        try {
            for (boolean alter : List.of(false, true)) {
                ModConfigs.ALTER_BLOCK_MATERIALS.set(alter);
                // Leave the full mesa-relief neighborhood around the sampled columns.
                for (int z = -32; z <= 32; z++)
                    fill(level, p.offset(-42, -16, z), p.offset(42, 0, z), strata.get(Math.floorMod(z, strata.size())));
                var center = Vec3.atBottomCenterOf(p.above());
                var blast = new NuclearDestruction(level, center, FISSION, null, null, level.getGameTime() - 500, 125, .25);
                try {
                    blast.impact(3000);
                    while (blast.ready(500)) blast.advance(64, 512);
                    test.assertTrue(blast.finished(), "thermal and excavation passes drained");
                } finally {
                    blast.close();
                }
                var colors = new java.util.HashSet<Block>();
                for (int z = -12; z <= 12; z++)
                    for (int x = -24; x <= 24; x++)
                        for (int y = -16; y <= 0; y++) {
                            var q = p.offset(x, y, z);
                            var state = level.getBlockState(q);
                            if (state.isAir() || state.is(strata.get(Math.floorMod(z, strata.size())))) continue;
                            test.assertTrue(alter, "default altered original stratum at " + q);
                            colors.add(state.getBlock());
                        }
                test.assertTrue(level.isEmptyBlock(p.below(5)), "core excavated in both modes");
                if (alter) test.assertTrue(colors.containsAll(List.of(Blocks.TINTED_GLASS, Blocks.BROWN_STAINED_GLASS,
                        Blocks.SMOOTH_SANDSTONE, Blocks.SMOOTH_RED_SANDSTONE, Blocks.GRAY_TERRACOTTA)),
                        "hot and warm surface transitions " + colors);

                // Airburst above the coupling height. This flat pad receives only the direct flash.
                var pad = p.above(15);
                fill(level, pad.offset(-18, -3, -18), pad.offset(18, 0, 18), Blocks.RED_SAND);
                var airburst = new NuclearDestruction(level, Vec3.atCenterOf(pad.above(13)), FISSION, null, null,
                        level.getGameTime() - 500, 125, .25);
                try {
                    airburst.impact(3000);
                    while (airburst.ready(500)) airburst.advance(64, 512);
                } finally {
                    airburst.close();
                }
                test.assertTrue(level.getBlockState(pad).is(alter ? Blocks.SMOOTH_RED_SANDSTONE : Blocks.RED_SAND),
                        "direct flash on original surface, alter=" + alter + " got " + level.getBlockState(pad));
                fill(level, pad.offset(-18, -3, -18), pad.offset(18, 0, 18), Blocks.AIR);
            }
        } finally {
            ModConfigs.ALTER_BLOCK_MATERIALS.set(previous);
        }
        test.succeed();
    }

    private static NuclearCrater crater(IgnitionTerrain view, Vec3 center, boolean fusion, double scale, long seed) {
        var p = new CraterProfile(fusion, scale, (fusion ? 150 : 120) * scale, 270, seed);
        var flash = new ThermalFlash(view, new BlastSight(view.blocks, center), center, p.range);
        return new NuclearCrater(view, center, p, flash, (x, y, z, power, excavation) -> {}, null);
    }

    @GameTest(template = ARENA, skyAccess = true, batch = "nuclear_latency_e", timeoutTicks = 7000)
    public static void scaledStoneLatency(GameTestHelper test) {
        benchmark(test, FISSION, "stone2");
    }

    @GameTest(template = ARENA, skyAccess = true, batch = "single_front")
    public static void firstColumnCutTracksWaveDepth(GameTestHelper test) {
        var level = test.getLevel();
        var bed = test.absolutePos(new BlockPos(52, 35, 35));
        fill(level, bed.offset(-36, -20, -28), bed.offset(36, 0, 28), Blocks.ANDESITE);
        var center = Vec3.atBottomCenterOf(bed.above());
        var context = new Explosion(level, null, center.x, center.y, center.z, 12, false, Explosion.BlockInteraction.DESTROY);
        var blocks = new BlastBlocks(level, context, new SplittableRandom(72), 0, 0);
        var profile = new CraterProfile(false, .5, 60, 270, 72);
        // Both probes are successive columns inside one 4×4 work tile.
        var first = bed.east(14).north(2);
        var next = first.east();
        double r = profile.radius(14, -2);
        test.assertTrue(r > .35 * profile.core, "probe outside the inner bowl");
        try (var view = new IgnitionTerrain(blocks, center, 100)) {
            var crater = crater(view, center, false, .5, 72);
            for (int age = 0; age < 100; age++) {
                while (crater.ready(age) && !level.isEmptyBlock(next)) crater.advance(age, 1, 512);
                if (!level.isEmptyBlock(next)) continue;
                int expected = (int) -Math.round(-profile.depth(r, 0));
                int actual = first.getY() + 1 - level.getHeight(Heightmap.Types.WORLD_SURFACE, first.getX(), first.getZ());
                test.assertTrue(expected > 1 && actual == expected,
                        "first pass reached " + actual + " of " + expected + " blocks at tick " + age);
                test.succeed();
                return;
            }
        }
        test.fail("wave did not reach the probes");
    }

    @GameTest(template = ARENA, skyAccess = true, batch = "outer_vertical_window")
    public static void sustainedWindowKeepsHighOuterDeck(GameTestHelper test) {
        var level = test.getLevel();
        var anchor = test.absolutePos(new BlockPos(52, 33, 36));
        // Other batches can leave tall terrain above the template's cleared volume. The two
        // glass decks must be the only structures above this flat bed in the ignition snapshot.
        int terrain = StrikeDestructionGameTests.highestSurface(level, anchor.offset(-52, 0, -22), anchor.offset(52, 0, 22));
        var bed = anchor.atY(Math.max(anchor.getY(), terrain + 14));
        fill(level, bed.offset(-52, -14, -22), bed.offset(52, 0, 22), Blocks.STONE);
        var center = Vec3.atBottomCenterOf(bed.above());
        var profile = new CraterProfile(false, .25, 30, 270, 72);
        var context = new Explosion(level, null, center.x, center.y, center.z, 14, false, Explosion.BlockInteraction.DESTROY);
        var blocks = new BlastBlocks(level, context, new SplittableRandom(72), 0, 0);
        int outer = 25;
        while (profile.structureHeight(profile.radius(outer, 0)) > 6) outer++;
        var innerSite = bed.east(16);
        var outerSite = bed.east(outer);
        for (var site : List.of(innerSite, outerSite)) {
            set(level, site.above(), Blocks.GLASS);
            set(level, site.above(8), Blocks.GLASS);
        }
        try (var view = new IgnitionTerrain(blocks, center, 60)) {
            var crater = crater(view, center, false, .25, 72);
            while (!crater.carved()) crater.advance(500, 41, 257);
        }
        test.assertTrue(level.isEmptyBlock(innerSite.above(8)) && level.getBlockState(outerSite.above(8)).is(Blocks.GLASS),
                "only the near-core window reached the upper deck");
        int[] depths = new int[2];
        var sites = List.of(innerSite, outerSite);
        for (int i = 0; i < sites.size(); i++) {
            var site = sites.get(i);
            while (depths[i] < 14 && level.isEmptyBlock(site.below(depths[i]))) depths[i]++;
            int expected = (int) -Math.round(-profile.depth(profile.radius(site.getX() - bed.getX(), 0), 0));
            test.assertTrue(depths[i] == expected, "measured bed cut " + depths[i] + ", expected " + expected);
        }
        test.assertTrue(level.isEmptyBlock(outerSite.above()) && depths[0] > depths[1],
                "outer surface and shallow bed, depths " + java.util.Arrays.toString(depths));
        test.succeed();
    }

    @GameTest(template = ARENA, skyAccess = true, batch = "symmetric_excavation")
    public static void partialFrontVisitsFourQuadrantsOnce(GameTestHelper test) {
        var level = test.getLevel();
        var bed = test.absolutePos(new BlockPos(51, 42, 36));
        fill(level, bed.offset(-40, -12, -40), bed.offset(40, 0, 40), Blocks.STONE);
        var center = Vec3.atBottomCenterOf(bed.above());
        var profile = new CraterProfile(false, .5, 60, 270, 72);
        var context = new Explosion(level, null, center.x, center.y, center.z, 12, false, Explosion.BlockInteraction.DESTROY);
        var blocks = new BlastBlocks(level, context, new SplittableRandom(72), 0, 0);
        var visited = new java.util.HashSet<Long>();
        int[] innerCounts = new int[4], outerCounts = new int[4];
        try (var view = new IgnitionTerrain(blocks, center, 90)) {
            var crater = new NuclearCrater(view, center, profile,
                    new ThermalFlash(view, new BlastSight(blocks, center), center, profile.range),
                    (x, y, z, power, cut) -> {
                        if (!cut) return;
                        int dx = Math.floorDiv(x - bed.getX() + 2, 4);
                        int dz = Math.floorDiv(z - bed.getZ() + 2, 4);
                        if (!visited.add(ChunkPos.asLong(dx, dz))) test.fail("tile excavated twice at " + dx + ", " + dz);
                        int sq = dx * dx + dz * dz;
                        if (sq == 0 || sq > 81 || sq > 36 && sq < 64) return;
                        // The outer annulus spans 32–36 blocks, beyond the 28-block core.
                        var counts = sq <= 36 ? innerCounts : outerCounts;
                        int quadrant = dx > 0 && dz >= 0 ? 0 : dz > 0 && dx <= 0 ? 1 : dx < 0 && dz <= 0 ? 2 : 3;
                        counts[quadrant]++;
                        var summary = java.util.Arrays.stream(counts).summaryStatistics();
                        test.assertTrue(summary.getMax() - summary.getMin() <= 1, "asymmetric partial ring");
                    }, null);
            while (!crater.carved()) crater.advance(500, 37, 193);
        }
        for (int q = 0; q < 4; q++)
            test.assertTrue(innerCounts[q] == 28 && outerCounts[q] == 15, "incomplete front in quadrant " + q);
        test.succeed();
    }

    @GameTest(template = ARENA, skyAccess = true, batch = "crater_threads")
    public static void workerCountPreservesEveryBlock(GameTestHelper test) {
        var level = test.getLevel();
        var bed = test.absolutePos(new BlockPos(52, 35, 35));
        var center = Vec3.atBottomCenterOf(bed.above());
        var from = bed.offset(-40, -15, -40);
        var to = bed.offset(40, 15, 40);
        var materials = diverseRock();
        var states = new int[81 * 31 * 81];
        int saved = ModConfigs.WORKER_THREADS.get();
        try {
            for (int threads : new int[] {1, 4}) {
                ModConfigs.WORKER_THREADS.set(threads);
                for (var pos : BlockPos.betweenClosed(from, to)) {
                    int x = pos.getX() - bed.getX(), z = pos.getZ() - bed.getZ(), y = pos.getY() - bed.getY();
                    Block material = y <= (x >= 4 && Math.abs(z) < 16 ? 9 : 0)
                            ? materials[Math.floorMod(x + y + z, materials.length)] : Blocks.AIR;
                    if (x >= 4 && x <= 6 && Math.abs(z) <= 1 && y > 9) material = Blocks.YELLOW_TERRACOTTA;
                    if (x == -3 && Math.abs(z) < 3 && Math.abs(y) < 6) material = Blocks.BEDROCK;
                    set(level, pos, material);
                }
                var context = new Explosion(level, null, center.x, center.y, center.z, 12, false,
                        Explosion.BlockInteraction.DESTROY);
                var blocks = new BlastBlocks(level, context, new SplittableRandom(880), 0, 0);
                try (var view = new IgnitionTerrain(blocks, center, 60)) {
                    var crater = crater(view, center, false, .25, 880);
                    for (int age = 0; !crater.carved(); age++) {
                        while (crater.ready(age)) crater.advance(age, 97, 521);
                    }
                    while (!crater.finished()) crater.finishSurface(97, 521);
                }
                test.assertTrue(level.isEmptyBlock(bed.below(3)) && level.getBlockState(bed.west(3)).is(Blocks.BEDROCK),
                        "workers excavated the center and retained the shield");
                int i = 0;
                for (var pos : BlockPos.betweenClosed(from, to)) {
                    int id = Block.getId(level.getBlockState(pos));
                    if (threads == 1) states[i] = id;
                    else if (states[i] != id) test.fail("worker count changed block at " + pos);
                    i++;
                }
            }
        } finally {
            ModConfigs.WORKER_THREADS.set(saved);
        }
        test.succeed();
    }

    private static Block[] diverseRock() {
        var limestone = net.minecraft.core.registries.BuiltInRegistries.BLOCK.get(
                net.minecraft.resources.ResourceLocation.parse("create:limestone"));
        if (limestone == Blocks.AIR) throw new IllegalStateException("Create limestone missing");
        return new Block[] {Blocks.GRANITE, Blocks.ANDESITE, Blocks.DEEPSLATE, Blocks.COPPER_ORE,
                Blocks.ORANGE_TERRACOTTA, limestone, Blocks.DIORITE, Blocks.TUFF};
    }

    @GameTest(template = ARENA, skyAccess = true, batch = "complex_mountain_latency", timeoutTicks = 5000)
    public static void variedMountainLatency(GameTestHelper test) {
        benchmark(test, FUSION, "mountain");
    }

    private static void benchmark(GameTestHelper test, StrikeImpactVfxPreset preset, String scenario) {
        var level = test.getLevel();
        // Isolate the complete footprint from other test structures. Acquire tickets only in fixture setup.
        var top = test.absolutePos(new BlockPos(
                62,
                100,
                1060 + List.of("stone", "mesa", "water", "overlap", "stone2", "forest", "mountain").indexOf(scenario) * 512));
        int scale = scenario.equals("stone2") ? 2 : 1;
        int radius = (int) CraterProfile.coreRadius(preset == FUSION, scale);
        double mach = new StrikeWaveMath.Variation(1, 1, preset.duration, 1).fragileRange(preset, scale);
        int extent = (int) Math.ceil(Math.max(mach, preset.ring * scale * CraterProfile.RANGE_PER_RING * 1.054) * 1.08) + 16;
        Block[] mountain = diverseRock();
        var deepest = new CraterProfile(preset == FUSION, scale, preset.ring * scale * 1.08, 1, 0);
        var tickets = new ArrayList<ChunkPos>();
        var footprint = new ArrayList<ChunkPos>();
        for (int cx = (top.getX() - extent) >> 4; cx <= (top.getX() + extent) >> 4; cx++) {
            for (int cz = (top.getZ() - extent) >> 4; cz <= (top.getZ() + extent) >> 4; cz++) {
                var chunk = new ChunkPos(cx, cz);
                footprint.add(chunk);
                if (level.setChunkForced(cx, cz, true)) tickets.add(chunk);
            }
        }
        // The tickets hold these full chunks through the drain. Observe them without acquiring
        // or refreshing a chunk ticket on every timed tick.
        var observed = footprint.stream().map(ch -> level.getChunk(ch.x, ch.z)).toList();
        var q = new BlockPos.MutableBlockPos();
        for (int x = -extent; x <= extent; x++)
            for (int z = -extent; z <= extent; z++) {
                double r = Math.hypot(x, z);
                if (r > extent) continue;
                // Leave solid substrate beneath even the widest lobe. A breach into the empty
                // space below a suspended test disc would benchmark a draining reservoir.
                int depth = 8 + (int) Math.ceil(deepest.depth(r / 1.053, 0));
                if (r <= radius) depth = Math.max(depth, (preset == FUSION ? 46 : 34) * scale + 8);
                // Keep the same thickness of rock below the bed as in the dry fixture.
                if (scenario.equals("water")) depth += 18;
                int cliff = scenario.equals("mesa") && x >= 4 && x < 52 ? 24 : 0;
                if (scenario.equals("mountain"))
                    cliff = (int) Math.round(12 * Math.sin(x * .18) * Math.sin(z * .07)
                            + 18 * Math.sin(z * .10) + (x > 4 && x < 26 ? 16 : 0));
                for (int y = Math.min(-depth, cliff - depth); y <= cliff; y++) {
                    Block material = scenario.equals("water") && r < extent - 3 && y > -18
                            ? Blocks.WATER
                            : cliff > 0 && y >= 0
                                    ? (y % 4 == 0 ? Blocks.YELLOW_TERRACOTTA : Blocks.RED_TERRACOTTA)
                                    : Blocks.STONE;
                    if (scenario.equals("mountain")) material = mountain[Math.floorMod(y + (x >> 3) + (z >> 4), mountain.length)];
                    set(level, q.setWithOffset(top, x, y, z), material);
                }
                if (x % 9 == 0 && z % 9 == 0 && cliff == 0) set(level, q.setWithOffset(top, x, 1, z), Blocks.GLASS);
            }
        var cave = top.offset(radius + 2, -24, 3);
        if (scenario.equals("water"))
            fill(level, cave, cave.east(4).above(), Blocks.AIR);
        if (scenario.equals("mesa")) {
            // Time the original striped plateau with a 70-block spire above its foot.
            var spire = top.east(25);
            fill(level, spire.offset(-2, 25, -2), spire.offset(2, 70, 2), Blocks.ORANGE_TERRACOTTA);
        }
        if (scenario.equals("forest")) {
            // Two overlapping crown levels across the shoulder. Persistent foliage exposes any missed edits.
            for (int x = 84; x < 124; x++) for (int z = -15; z <= 15; z++) {
                for (int y = 5; y <= 9; y++) leaves(level, q.setWithOffset(top, x, y, z));
                for (int y = 20; y <= 28; y++) leaves(level, q.setWithOffset(top, x, y, z));
                if (x % 5 == 0 && z % 5 == 0)
                    fill(level, top.offset(x, 1, z), top.offset(x, 21, z), Blocks.OAK_LOG);
            }
        }
        var center = Vec3.atBottomCenterOf(top.above());
        var light = level.getChunkSource().getLightEngine();
        var lit = CompletableFuture.allOf(footprint.stream()
                .map(chunk -> light.waitForPendingTasks(chunk.x, chunk.z))
                .toArray(CompletableFuture[]::new));
        long[] start = new long[1];
        List<Long> ticks = new ArrayList<>();
        var cadence = new BenchmarkClock();
        Consumer<ServerTickEvent.Pre> pre = e -> start[0] = System.nanoTime();
        long[] postStart = {0}, maxTick = {0}, maxBeforePost = {0}, maxEpochMillis = {0};
        Consumer<ServerTickEvent.Post> beforeTerrain = e -> postStart[0] = System.nanoTime();
        Consumer<ServerTickEvent.Post> post = e -> {
            if (start[0] == 0) return;
            long elapsedNanos = System.nanoTime() - start[0];
            ticks.add(elapsedNanos);
            cadence.afterTick(e.getServer(), start[0]);
            if (elapsedNanos > maxTick[0]) {
                maxTick[0] = elapsedNanos;
                maxBeforePost[0] = postStart[0] - start[0];
                maxEpochMillis[0] = System.currentTimeMillis();
            }
        };
        level.getServer().managedBlock(() -> {
            light.tryScheduleUpdate();
            return lit.isDone();
        });
        int[] elapsed = {-1};
        // Sample an unobstructed radius on the original bed, including under the 18-block water column.
        var bed = scenario.equals("water") ? top.below(18) : top;
        var frontProbes = List.of(bed.west(preset.ring * scale / 2), bed.west(preset.ring * scale * 3 / 5));
        var originalProbes = frontProbes.stream().map(level::getBlockState).toList();
        int[] arrival = {-1, -1};
        boolean[] vacuum = {false};
        int[] setupIdle = {0}, coreDone = {-1}, frontDone = {-1};
        int[] drained = {0}, workDone = {-1}, peakFluidTicks = {0};
        long[] peakHeap = {0};
        var runtime = Runtime.getRuntime();
        test.onEachTick(() -> {
            // Fixture construction schedules its own water updates. Drain them before starting the clock.
            if (elapsed[0] == 9) {
                if (light.hasLightWork() || level.getChunkSource().getPendingTasksCount() > 0
                        || observed.stream().anyMatch(chunk -> chunk.getFluidTicks().count() > 0)) {
                    setupIdle[0] = 0;
                    return;
                }
                if (++setupIdle[0] < 5) return;
            }
            int t = ++elapsed[0];
            if (t >= 11) peakHeap[0] = Math.max(peakHeap[0], runtime.totalMemory() - runtime.freeMemory());
            if (t == 10) {
                test.assertTrue(
                        level.tickRateManager().tickrate() == 20 && ModConfigs.destructionPowerMultiplier() == 1
                                && ModConfigs.destructionRadiusMultiplier() == 1
                                && ModConfigs.destructionMaxBlocksPerTick() == 180000,
                        "benchmark requires 20 TPS and default settings");
                NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, ServerTickEvent.Pre.class, pre);
                NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, ServerTickEvent.Post.class, beforeTerrain);
                NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, ServerTickEvent.Post.class, post);
            }
            if (t == 11) {
                double previous = ModConfigs.destructionRadiusMultiplier();
                try {
                    ModConfigs.DESTRUCTION_RADIUS_MULTIPLIER.set((double) scale);
                    StrikeDestructionManager.trigger(level, center, preset, null, null);
                } finally {
                    ModConfigs.DESTRUCTION_RADIUS_MULTIPLIER.set(previous);
                }
                if (scenario.equals("overlap"))
                    StrikeDestructionManager.trigger(level, center.add(14, 0, 9), FISSION, null, null);
            }
            if (t >= 12) {
                if (coreDone[0] < 0 && StrikeDestructionManager.carved(level, true)) coreDone[0] = t - 12;
                if (frontDone[0] < 0 && StrikeDestructionManager.carved(level, false)) frontDone[0] = t - 12;
                if (scenario.equals("water") && !vacuum[0])
                    vacuum[0] = level.isEmptyBlock(top) && level.isEmptyBlock(bed.below(12)) && level.isEmptyBlock(bed.above(9));
                for (int i = 0; i < frontProbes.size(); i++)
                    if (arrival[i] < 0 && level.getBlockState(frontProbes.get(i)) != originalProbes.get(i))
                        arrival[i] = t - 12;
            }
            if (t >= 12 && workDone[0] < 0 && StrikeDestructionManager.activeTasks(level) == 0) workDone[0] = t - 12;
            int pendingFluids = 0;
            if (t >= 11 && (scenario.equals("water") || workDone[0] >= 0)) {
                for (var chunk : observed) pendingFluids += chunk.getFluidTicks().count();
                peakFluidTicks[0] = Math.max(peakFluidTicks[0], pendingFluids);
            }
            if (workDone[0] < 0
                    || light.hasLightWork()
                    || pendingFluids > 0
                    || level.getChunkSource().getPendingTasksCount() > 0) {
                drained[0] = 0;
                return;
            }
            if (++drained[0] < 5) return;
            NeoForge.EVENT_BUS.unregister(beforeTerrain);
            NeoForge.EVENT_BUS.unregister(pre);
            NeoForge.EVENT_BUS.unregister(post);
            double tps = cadence.measuredTps();
            for (var ticket : tickets) level.setChunkForced(ticket.x, ticket.z, false);
            long[] sorted = ticks.stream().mapToLong(Long::longValue).sorted().toArray();
            long worst = sorted[sorted.length - 1];
            CBCStratagems.LOGGER.info(
                    "Nuclear benchmark {} {} ticks {} p95 {} p99.9 {} max {} worstAge {} ignition {} workDone {}"
                            + " peakHeapMiB {}",
                    scenario,
                    preset,
                    sorted.length,
                    ms(sorted[(int) Math.ceil(sorted.length * .95) - 1]),
                    ms(sorted[(int) Math.ceil(sorted.length * .999) - 1]),
                    ms(worst),
                    ticks.indexOf(worst),
                    ms(ticks.getFirst()),
                    workDone[0],
                    peakHeap[0] >> 20);
            CBCStratagems.LOGGER.info("Worst tick {} ended at {} before Post {} ms, Post {} ms", scenario,
                    java.time.Instant.ofEpochMilli(maxEpochMillis[0]), ms(maxBeforePost[0]), ms(worst - maxBeforePost[0]));
            CBCStratagems.LOGGER.info("Ground front {} at 50% and 60% of dust ring: ticks {} / {}",
                    scenario, arrival[0], arrival[1]);
            CBCStratagems.LOGGER.info("Measured cadence {} {} TPS, core complete {}, outer complete {}", scenario,
                    tps, coreDone[0], frontDone[0]);
            test.assertTrue(tps >= 19 && tps <= 20.5, "wall-clock benchmark cadence " + tps);
            test.assertTrue(arrival[0] >= 0 && arrival[1] >= 0, "wave crossed both surface probes");
            if (scenario.equals("mesa")) {
                int last = level.getHeight(Heightmap.Types.WORLD_SURFACE, top.getX() - 93, top.getZ() + 2);
                for (int r = 94; r <= 96; r++) {
                    int h = level.getHeight(Heightmap.Types.WORLD_SURFACE, top.getX() - r, top.getZ() + 2);
                    test.assertTrue(
                            h >= last && h - last <= 1, "flat fusion shoulder at r=" + r + " was " + last + " -> " + h);
                    last = h;
                }
            }
            if (scenario.equals("water")) {
                CBCStratagems.LOGGER.info("Ocean fluid queue peak {} drained {}", peakFluidTicks[0], pendingFluids);
                test.assertTrue(peakFluidTicks[0] > 0 && !level.getFluidState(cave).isEmpty(),
                        "vanilla backflow reached an originally dry opening in the excavated basin");
                for (int r = 0; r < preset.ring * CraterProfile.RANGE_PER_RING; r += 5) {
                    int substrate = 8 + (int) Math.ceil(deepest.depth(r / 1.053, 0));
                    test.assertTrue(level.getBlockState(bed.west(r).below(substrate)).is(Blocks.STONE),
                            "ocean fixture retained a solid floor at r=" + r);
                }
                test.assertTrue(vacuum[0], "the waterline and deep central bed were air before backflow");
                for (var face : Direction.Plane.HORIZONTAL) {
                    boolean refilled = false;
                    for (int r = radius - 8; r < radius && !refilled; r++)
                        for (int y = 1; y <= 16 && !refilled; y++)
                            refilled = !level.getFluidState(bed.relative(face, r).below(y)).isEmpty();
                    test.assertTrue(refilled, "vanilla water reentered the excavated core below the bed on " + face);
                }
            } else
                test.assertTrue(level.isEmptyBlock(top.below(25)), "continuous deep crater floor");
            if (scenario.equals("forest")) {
                for (var leaf : BlockPos.betweenClosed(top.offset(85, 27, -14), top.offset(98, 28, 14)))
                    test.assertTrue(level.isEmptyBlock(leaf), "forest canopy remained at " + leaf);
            }
            test.assertTrue(worst < 35_000_000L, "worst whole strike tick " + ms(worst) + " ms");
            test.assertTrue(
                    level.getEntitiesOfClass(ItemEntity.class, new AABB(top).inflate(extent))
                            .isEmpty(),
                    "zero nuclear loot");
            test.succeed();
        });
    }

    public static void succeedWhenIdle(GameTestHelper test) {
        test.succeedWhen(() ->
                test.assertTrue(StrikeDestructionManager.activeTasks(test.getLevel()) == 0, "strike still active"));
    }

    private static double ms(long nanos) {
        return Math.round(nanos / 1000.0) / 1000.0;
    }

    private static Cow cow(ServerLevel level, BlockPos p) {
        var cow = EntityType.COW.create(level);
        cow.setNoAi(true);
        cow.setNoGravity(true);
        cow.moveTo(Vec3.atBottomCenterOf(p));
        cow.getAttribute(Attributes.MAX_HEALTH).setBaseValue(200);
        cow.setHealth(200);
        level.addFreshEntity(cow);
        return cow;
    }

    private static void set(ServerLevel level, BlockPos pos, Block block) {
        level.setBlock(pos, block.defaultBlockState(), FLAGS);
    }

    private static void leaves(ServerLevel level, BlockPos pos) {
        level.setBlock(pos, Blocks.OAK_LEAVES.defaultBlockState().setValue(LeavesBlock.PERSISTENT, true), FLAGS);
    }

    private static void fill(ServerLevel level, BlockPos a, BlockPos b, Block block) {
        for (var p : BlockPos.betweenClosed(a, b)) set(level, p, block);
    }
}
