package com.aeroseira.cbcstratagems.destruction;

import com.aeroseira.cbcstratagems.CBCStratagems;
import java.util.List;
import java.util.SplittableRandom;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.registries.RegisterEvent;

@GameTestHolder("minecraft")
@PrefixGameTestTemplate(false)
@EventBusSubscriber(modid = CBCStratagems.MOD_ID)
public class SurfaceWaveGameTests {
    @SubscribeEvent
    public static void register(RegisterEvent event) {
        event.register(Registries.BLOCK, registry -> {
            float belowDirt = Math.nextDown(0.5f);
            registry.register(CBCStratagems.id("test_wave_decor"), new Block(Block.Properties.of()
                    .noOcclusion().strength(belowDirt)));
            registry.register(CBCStratagems.id("test_wave_soil"), new Block(Block.Properties.of()
                    .noOcclusion().strength(belowDirt).mapColor(MapColor.DIRT).sound(SoundType.GRAVEL)));
            registry.register(CBCStratagems.id("test_wave_hardness"), new Block(Block.Properties.of()
                    .noOcclusion().strength(0.5f, belowDirt)));
            registry.register(CBCStratagems.id("test_wave_resistance"), new Block(Block.Properties.of()
                    .noOcclusion().strength(belowDirt, 0.5f)));
        });
    }

    private static Block fixture(String name) {
        return BuiltInRegistries.BLOCK.getOptional(CBCStratagems.id("test_wave_" + name)).orElseThrow();
    }

    private static void assertFragility(GameTestHelper test, BlockState state, boolean fragile, boolean nuclear) {
        test.assertTrue(SurfaceWave.fragile(state) == fragile, "conventional fragility of " + state);
        test.assertTrue(SurfaceWave.nuclearFragile(state) == nuclear, "Mach fragility of " + state);
    }

    @GameTest(template = "cbc_stratagems/destruction_arena", skyAccess = true, batch = "mach_fragility")
    public static void machSweepsDecorAndPreservesGround(GameTestHelper test) {
        var decor = fixture("decor");
        var soil = fixture("soil");
        for (var block : List.of(Blocks.SUGAR_CANE, Blocks.CACTUS, Blocks.SCAFFOLDING, Blocks.WHITE_CARPET,
                Blocks.FLOWER_POT, Blocks.GLOW_LICHEN, Blocks.MOSS_CARPET, Blocks.OAK_LEAVES, Blocks.GLASS,
                Blocks.SNOW, Blocks.DANDELION, Blocks.CANDLE, Blocks.HANGING_ROOTS, decor))
            assertFragility(test, block.defaultBlockState(), true, true);
        for (var block : List.of(Blocks.DIRT, Blocks.GRASS_BLOCK, Blocks.COARSE_DIRT, Blocks.PODZOL,
                Blocks.MOSS_BLOCK, Blocks.SAND, Blocks.GRAVEL, Blocks.MUD, Blocks.STONE, Blocks.OAK_LOG,
                Blocks.OAK_PLANKS, Blocks.OAK_SAPLING, Blocks.WHITE_BED, Blocks.TNT, Blocks.WATER,
                Blocks.BEDROCK, Blocks.CHEST, Blocks.AIR, Blocks.RAIL, soil, fixture("hardness"), fixture("resistance")))
            assertFragility(test, block.defaultBlockState(), false, false);
        for (var block : List.of(Blocks.SNOW_BLOCK, Blocks.POWDER_SNOW))
            assertFragility(test, block.defaultBlockState(), false, true);
        assertFragility(test, Blocks.GLOW_LICHEN.defaultBlockState().setValue(BlockStateProperties.WATERLOGGED, true),
                false, false);
        assertFragility(test, Blocks.LANTERN.defaultBlockState().setValue(BlockStateProperties.WATERLOGGED, true),
                true, true);
        test.assertTrue(NuclearSurface.softSoil(soil.defaultBlockState()), "untagged soil fixture matches softSoil");

        var level = test.getLevel();
        var bed = test.absolutePos(new BlockPos(48, 16, 36));
        var supports = List.of(Blocks.DIRT, Blocks.SAND, Blocks.GRASS_BLOCK, Blocks.MOSS_BLOCK, Blocks.OAK_LOG, soil);
        var targets = List.of(Blocks.SUGAR_CANE, Blocks.CACTUS, Blocks.WHITE_CARPET, Blocks.MOSS_CARPET, Blocks.FLOWER_POT, decor);
        int flags = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
        level.setBlock(bed.north(), Blocks.WATER.defaultBlockState(), flags);
        for (int i = 0; i < targets.size(); i++) {
            var p = bed.east(2 * i);
            level.setBlock(p, supports.get(i).defaultBlockState(), flags);
            level.setBlock(p.above(), targets.get(i).defaultBlockState(), flags);
            test.assertTrue(level.getBlockState(p.above()).is(targets.get(i)), "missing fixture at " + p.above());
        }
        var center = Vec3.atCenterOf(bed.offset(4, 4, 0));
        var context = new Explosion(level, null, center.x, center.y, center.z, 12, false, Explosion.BlockInteraction.DESTROY);
        var blocks = new BlastBlocks(level, context, new SplittableRandom(74), 0, 0);
        try (var terrain = new IgnitionTerrain(blocks, center, 16); var drops = blocks.limitDrops()) {
            var wave = new NuclearMachWave(terrain, center, 16, 74);
            test.assertTrue(wave.ready(16), "Mach wave must reach the support beneath its origin");
            while (wave.ready(16)) wave.advance(16, 128, 1024);
        }
        for (int i = 0; i < targets.size(); i++) {
            var p = bed.east(2 * i);
            test.assertTrue(level.isEmptyBlock(p.above()), "Mach wave missed " + targets.get(i));
            test.assertTrue(level.getBlockState(p).is(supports.get(i)), "Mach wave removed " + supports.get(i));
        }
        test.succeed();
    }
}
