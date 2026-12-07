package com.aeroseira.cbcstratagems.destruction;

import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.synth.ImprovedNoise;
import net.minecraft.world.level.material.MapColor;
import net.neoforged.neoforge.common.Tags;

final class NuclearSurface {
    private static final ImprovedNoise GEOLOGY = new ImprovedNoise(RandomSource.create(418172L));

    // Only inert vanilla cubes can bypass Level.setBlock.
    private static final Set<Block> ADDITIONAL_INERT = Set.of(
            Blocks.GRASS_BLOCK, Blocks.COARSE_DIRT, Blocks.GRANITE, Blocks.DIORITE, Blocks.ANDESITE, Blocks.TUFF,
            Blocks.COPPER_ORE, Blocks.DEEPSLATE_COPPER_ORE, Blocks.IRON_ORE, Blocks.DEEPSLATE_IRON_ORE,
            Blocks.COAL_ORE, Blocks.DEEPSLATE_COAL_ORE, Blocks.GOLD_ORE, Blocks.DEEPSLATE_GOLD_ORE,
            Blocks.LAPIS_ORE, Blocks.DEEPSLATE_LAPIS_ORE, Blocks.EMERALD_ORE, Blocks.DEEPSLATE_EMERALD_ORE,
            Blocks.DIAMOND_ORE, Blocks.DEEPSLATE_DIAMOND_ORE, Blocks.NETHER_GOLD_ORE, Blocks.NETHER_QUARTZ_ORE);
    private static final Set<Block> INERT_ROCK = Set.of(
            Blocks.STONE, Blocks.DEEPSLATE, Blocks.SANDSTONE, Blocks.RED_SANDSTONE, Blocks.DIRT,
            Blocks.STONE_BRICKS, Blocks.BRICKS, Blocks.COBBLESTONE, Blocks.TERRACOTTA,
            Blocks.WHITE_TERRACOTTA, Blocks.ORANGE_TERRACOTTA, Blocks.MAGENTA_TERRACOTTA,
            Blocks.LIGHT_BLUE_TERRACOTTA, Blocks.YELLOW_TERRACOTTA, Blocks.LIME_TERRACOTTA,
            Blocks.PINK_TERRACOTTA, Blocks.GRAY_TERRACOTTA, Blocks.LIGHT_GRAY_TERRACOTTA,
            Blocks.CYAN_TERRACOTTA, Blocks.PURPLE_TERRACOTTA, Blocks.BLUE_TERRACOTTA,
            Blocks.BROWN_TERRACOTTA, Blocks.GREEN_TERRACOTTA, Blocks.RED_TERRACOTTA, Blocks.BLACK_TERRACOTTA);

    private NuclearSurface() {}

    static boolean inertRock(BlockState s) {
        return INERT_ROCK.contains(s.getBlock()) || ADDITIONAL_INERT.contains(s.getBlock());
    }

    static boolean rock(BlockState s) {
        return INERT_ROCK.contains(s.getBlock()) || s.is(BlockTags.TERRACOTTA) || moddedSandstone(s);
    }

    private static boolean moddedSandstone(BlockState s) {
        return s.is(Tags.Blocks.SANDSTONE_BLOCKS) && !RockColumns.vanilla(s) && !s.hasBlockEntity();
    }

    static boolean geology(BlockState s) {
        return rock(s)
                || s.is(Tags.Blocks.ORES)
                || s.is(Tags.Blocks.STONES)
                || SurfaceWave.naturalTerrain(s);
    }

    static boolean natural(BlockState s) {
        return geology(s) && !s.is(Blocks.STONE_BRICKS) && !s.is(Blocks.BRICKS) && !s.is(Blocks.COBBLESTONE);
    }

    static boolean softSoil(BlockState s) {
        if (s.isAir() || !s.getFluidState().isEmpty() || s.hasBlockEntity()) return false;
        if (s.is(BlockTags.DIRT) || s.is(BlockTags.SAND) || s.is(Blocks.GRAVEL) || s.is(Blocks.CLAY)
                || s.is(Blocks.MUD) || s.is(Blocks.FARMLAND) || s.is(Blocks.DIRT_PATH)
                || s.is(Blocks.SOUL_SAND) || s.is(Blocks.SOUL_SOIL)) return true;
        if (RockColumns.vanilla(s) || s.getBlock().getExplosionResistance() > .8f
                || geology(s) || s.is(Tags.Blocks.SANDSTONE_BLOCKS) || s.is(BlockTags.MINEABLE_WITH_PICKAXE)
                || s.is(BlockTags.MINEABLE_WITH_AXE) || s.is(BlockTags.LOGS) || s.is(BlockTags.PLANKS)
                // Only the original tag/type exclusions apply here. The physics fallback depends on softSoil.
                || SurfaceWave.fragileByTagOrType(s)) return false;
        var color = s.getBlock().defaultMapColor();
        var sound = s.getSoundType();
        return s.is(Tags.Blocks.GRAVELS) || s.is(Tags.Blocks.SANDS)
                || (s.is(BlockTags.MINEABLE_WITH_SHOVEL) || color == MapColor.DIRT || color == MapColor.GRASS)
                && (s.is(BlockTags.OVERWORLD_CARVER_REPLACEABLES) || sound == SoundType.GRAVEL
                || sound == SoundType.GRASS || sound == SoundType.ROOTED_DIRT || sound == SoundType.MUD
                || sound == SoundType.SAND || sound == SoundType.SOUL_SAND || sound == SoundType.SOUL_SOIL);
    }

    static Block finish(BlockState s, BlockPos p, double dose) {
        double q = dose + .11 * GEOLOGY.noise(p.getX() / 13., p.getY() / 10., p.getZ() / 13.);
        if (q < .17 || s.hasBlockEntity() || !geology(s)) return s.getBlock();
        boolean red = s.is(Blocks.RED_SAND) || s.is(Blocks.RED_SANDSTONE);
        if (red || s.is(BlockTags.SAND) || s.is(Blocks.SANDSTONE) || moddedSandstone(s)) {
            if (q > .55) return red ? Blocks.BROWN_STAINED_GLASS : Blocks.TINTED_GLASS;
            return red ? Blocks.SMOOTH_RED_SANDSTONE : Blocks.SMOOTH_SANDSTONE;
        }
        if (dose > .80 && q > .89 && GEOLOGY.noise(p.getX() / 8., p.getY() / 9., p.getZ() / 8.) > .38)
            return Blocks.MAGMA_BLOCK;
        if (q > .92) return Blocks.BLACKSTONE;
        if (q > .74) return Blocks.BASALT;
        if (s.is(BlockTags.TERRACOTTA)) {
            if (q > .54) return Blocks.GRAY_TERRACOTTA;
            if (q > .34) return Blocks.BROWN_TERRACOTTA;
            if (s.is(Blocks.WHITE_TERRACOTTA) || s.is(Blocks.LIGHT_GRAY_TERRACOTTA))
                return Blocks.LIGHT_GRAY_TERRACOTTA;
            if (s.is(Blocks.YELLOW_TERRACOTTA) || s.is(Blocks.ORANGE_TERRACOTTA)) return Blocks.TERRACOTTA;
            return s.getBlock();
        }
        return s.is(BlockTags.DIRT) && q < .48 ? Blocks.COARSE_DIRT : Blocks.TUFF;
    }

    static boolean vaporize(BlastBlocks blocks, BlockPos pos, BlockState state) {
        var fluid = state.getFluidState();
        var replacement = fluid.isEmpty() ? Blocks.AIR.defaultBlockState() : fluid.createLegacyBlock();
        boolean removed = fluid.isEmpty() ? blocks.clear(pos, state) : blocks.replace(pos, replacement);
        if (!removed) return false;
        for (var face : BlastBlocks.FACES) blocks.notifyFace(pos, face, true, replacement);
        return true;
    }
}
