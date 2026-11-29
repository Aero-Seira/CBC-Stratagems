// SPDX-License-Identifier: MIT
package com.aeroseira.cbcstratagems.destruction;

import com.aeroseira.cbcstratagems.CBCStratagems;
import com.aeroseira.cbcstratagems.registry.ModConfigs;
import com.aeroseira.cbcstratagems.stratagem.StrikeImpactVfxPreset;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.registries.RegisterEvent;

@GameTestHolder("minecraft")
@PrefixGameTestTemplate(false)
@EventBusSubscriber(modid = CBCStratagems.MOD_ID)
public class ContextualShieldGameTests {
    static final ResourceLocation ARMORED_MASONRY = CBCStratagems.id("test_armored_masonry");
    private static final ResourceLocation PANEL = CBCStratagems.id("test_contextual_panel");

    @SubscribeEvent
    public static void register(RegisterEvent event) {
        event.register(Registries.BLOCK, ARMORED_MASONRY, () -> new Block(Block.Properties.of().strength(3, 90)));
        event.register(Registries.BLOCK, PANEL, () -> new Block(Block.Properties.of().strength(2, 6)) {
            @Override
            public float getExplosionResistance(BlockState state, BlockGetter level, BlockPos pos, Explosion explosion) {
                return pos.getX() + .5 < explosion.center().x ? 3_600_000 : 6;
            }
        });
    }

    @GameTest(template = "cbc_stratagems/destruction_arena", skyAccess = true, batch = "corridor_palette")
    public static void diversePaletteUsesItsPhysicalCost(GameTestHelper test) {
        var level = test.getLevel();
        var p = test.absolutePos(new BlockPos(32, 120, 32));
        var base = new BlockPos(p.getX() & ~15, p.getY() & ~15, p.getZ() & ~15);
        var center = Vec3.atCenterOf(base.above(4));
        var materials = new Block[] {Blocks.GRANITE, Blocks.ANDESITE, Blocks.DEEPSLATE, Blocks.COPPER_ORE,
                Blocks.RED_TERRACOTTA, Blocks.BIRCH_LOG, Blocks.SPRUCE_LEAVES,
                BuiltInRegistries.BLOCK.get(ResourceLocation.parse("create:limestone"))};
        int flags = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
        for (int i = 0; i < materials.length; i++) level.setBlock(base.east(i), materials[i].defaultBlockState(), flags);
        var armor = base.offset(1, 1, 0);
        var ctx = new Explosion(level, null, center.x, center.y, center.z, 12, false, Explosion.BlockInteraction.DESTROY);
        double saved = ModConfigs.SHIELD_RESISTANCE_THRESHOLD.get();
        try {
            for (int stage = 0; stage < 3; stage++) {
                if (stage == 1) level.setBlock(armor, Blocks.OBSIDIAN.defaultBlockState(), flags);
                if (stage == 2) ModConfigs.SHIELD_RESISTANCE_THRESHOLD.set(1200D);
                var blocks = new BlastBlocks(level, ctx, new java.util.SplittableRandom(22), 0, 0);
                try (var view = new IgnitionTerrain(blocks, center, 32)) {
                    double bound = view.rays.corridor(base.getX() >> 4, base.getY() >> 4, base.getZ() >> 4);
                    test.assertTrue(switch (stage) {
                        case 0 -> bound == .12;
                        case 1 -> bound > .12 && Double.isFinite(bound);
                        default -> bound == Double.POSITIVE_INFINITY;
                    }, "palette bound at stage " + stage + " was " + bound);
                }
            }
        } finally {
            ModConfigs.SHIELD_RESISTANCE_THRESHOLD.set(saved);
        }
        test.succeed();
    }

    @GameTest(template = "cbc_stratagems/destruction_arena", skyAccess = true, batch = "contextual_shields")
    public static void moddedCoreUsesResistanceAtEachPosition(GameTestHelper test) {
        var level = test.getLevel();
        var p = test.absolutePos(new BlockPos(52, 30, 34));
        var center = Vec3.atCenterOf(p);
        var panel = BuiltInRegistries.BLOCK.get(PANEL);
        var limestone = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("create:limestone"));
        var zinc = BuiltInRegistries.BLOCK.get(ResourceLocation.parse("create:zinc_ore"));
        test.assertTrue(panel != Blocks.AIR && limestone != Blocks.AIR && zinc != Blocks.AIR
                && ModConfigs.SHIELD_RESISTANCE_THRESHOLD.get() == 3_600_000D, "registered materials and default threshold");
        int flags = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
        for (var pos : BlockPos.betweenClosed(p.offset(-15, -12, -10), p.offset(15, 0, 10)))
            level.setBlock(pos, (pos.getY() % 3 == 0 ? zinc : limestone).defaultBlockState(), flags);
        level.setBlock(p.east(3), panel.defaultBlockState(), flags);
        level.setBlock(p.west(3), panel.defaultBlockState(), flags);
        level.setBlock(p.south(3), Blocks.OBSIDIAN.defaultBlockState(), flags);
        level.setBlock(p.north(2), Blocks.LAVA.defaultBlockState(), flags);
        level.setBlock(p.north(3), Blocks.BUBBLE_COLUMN.defaultBlockState(), flags);
        level.setBlock(p.below(8), Blocks.BEDROCK.defaultBlockState(), flags);
        var blast = new NuclearDestruction(level, center, StrikeImpactVfxPreset.FISSION, null, null,
                level.getGameTime() - 500, 723, 1);
        try {
            blast.impact(512);
            while (blast.coreReady()) blast.carve(128, 1024);
            test.assertTrue(level.getBlockState(p.west(3)).is(panel) && level.isEmptyBlock(p.west(8)),
                    "contextually hard panel survives with air behind it");
            test.assertTrue(level.isEmptyBlock(p.north(2)) && level.isEmptyBlock(p.north(3))
                    && level.getBlockState(p.below(8)).is(Blocks.BEDROCK), "core vaporized lava and bubbles against bedrock");
            for (int r = 1; r <= 10; r++) {
                test.assertTrue(level.isEmptyBlock(p.east(r)) && level.isEmptyBlock(p.south(r)),
                        "ordinary panel and obsidian transmit through core at r=" + r);
                test.assertTrue(level.isEmptyBlock(p.offset(r, -6, r)), "continuous cut in modded ore and rock");
            }
        } finally {
            blast.close();
        }
        test.succeed();
    }
}
