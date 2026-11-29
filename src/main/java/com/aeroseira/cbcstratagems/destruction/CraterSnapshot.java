// SPDX-License-Identifier: MIT
package com.aeroseira.cbcstratagems.destruction;

import it.unimi.dsi.fastutil.objects.Reference2IntOpenHashMap;
import java.util.BitSet;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.PalettedContainer;

/** Frozen palettes and numeric properties. Only Capture and classify() may inspect game objects. */
final class CraterSnapshot {
    static final int AIR = 1, FLUID = 2, WATER = 4, NATURAL = 8, BED = 16, DECK = 32,
            ROCK = 64, CROWN = 128, DYNAMIC_SHAPE = 256, FRAGILE = 512, SOFT_SOIL = 1024;
    private record Section(PalettedContainer<BlockState> states, Reference2IntOpenHashMap<BlockState> traits,
                           BitSet fullShapes) {}

    private final Section[] sections;
    private final int[] tops;
    final int bottom;

    private CraterSnapshot(int bottom, int count, int[] tops) {
        this.tops = tops;
        this.bottom = bottom;
        sections = new Section[count];
    }

    /** Server-thread cursor. A complicated section can resolve positional shapes across several ticks. */
    static final class Capture {
        final CraterSnapshot snapshot;
        private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        private int sectionIndex, dynamicCell;

        Capture(IgnitionTerrain view, LevelChunk chunk) {
            snapshot = new CraterSnapshot(view.getMinBuildHeight(), chunk.getSectionsCount(), view.freezeHeights(chunk));
        }

        boolean step(IgnitionTerrain view, LevelChunk chunk, Reference2IntOpenHashMap<BlockState> cache) {
            while (sectionIndex < snapshot.sections.length) {
                int y = snapshot.bottom + sectionIndex * 16;
                var section = snapshot.sections[sectionIndex];
                if (section == null) {
                    var palette = view.freezePalette(chunk, y >> 4);
                    if (palette == null) {
                        sectionIndex++;
                        continue;
                    }
                    var traits = new Reference2IntOpenHashMap<BlockState>();
                    palette.getAll(s -> traits.put(s, cache.computeIfAbsent(s, CraterSnapshot::classify)));
                    boolean dynamic = traits.values().intStream().anyMatch(flags -> (flags & DYNAMIC_SHAPE) != 0);
                    section = new Section(palette, traits, dynamic ? new BitSet(4096) : null);
                    snapshot.sections[sectionIndex] = section;
                }
                if (section.fullShapes != null) {
                    int x = chunk.getPos().getMinBlockX(), z = chunk.getPos().getMinBlockZ();
                    int end = dynamicCell + 256;
                    for (; dynamicCell < end; dynamicCell++) {
                        int lx = dynamicCell & 15, lz = (dynamicCell >> 4) & 15, ly = dynamicCell >> 8;
                        var state = section.states.get(lx, ly, lz);
                        if ((section.traits.getInt(state) & DYNAMIC_SHAPE) != 0
                                && state.isCollisionShapeFullBlock(view, pos.set(x + lx, y + ly, z + lz)))
                            section.fullShapes.set(dynamicCell);
                    }
                    if (dynamicCell < 4096) return false;
                    dynamicCell = 0;
                }
                sectionIndex++;
                break;
            }
            return sectionIndex == snapshot.sections.length;
        }
    }

    private static int classify(BlockState s) {
        if (s.isAir()) return AIR;
        int flags = s.getFluidState().is(FluidTags.WATER) ? WATER : 0;
        if (TerrainTransmission.fluidOnly(s)) return flags | FLUID;
        if (NuclearSurface.softSoil(s)) flags |= SOFT_SOIL | NATURAL;
        else if (NuclearSurface.natural(s)) flags |= NATURAL;
        if (NuclearSurface.rock(s)) flags |= DECK;
        if (NuclearSurface.inertRock(s)) flags |= ROCK;
        if (CanopySweep.foliage(s) || s.is(BlockTags.LOGS)) flags |= CROWN;
        if (SurfaceWave.nuclearFragile(s)) flags |= FRAGILE;
        if ((flags & SOFT_SOIL) != 0 || NuclearSurface.geology(s)) flags |= BED;
        else if (!s.is(BlockTags.LOGS) && !s.is(BlockTags.LEAVES)) {
            if (s.getBlock().hasDynamicShape() || s.getClass() != BlockState.class) flags |= DYNAMIC_SHAPE;
            else if (s.isCollisionShapeFullBlock(EmptyBlockGetter.INSTANCE, BlockPos.ZERO)) flags |= BED;
        }
        return flags;
    }

    int traits(int x, int y, int z) {
        int index = (y - bottom) >> 4;
        if (index < 0 || index >= sections.length || sections[index] == null) return AIR;
        var section = sections[index];
        int flags = section.traits.getInt(section.states.get(x & 15, y & 15, z & 15));
        if ((flags & DYNAMIC_SHAPE) != 0 && section.fullShapes.get(((y & 15) << 8) | ((z & 15) << 4) | (x & 15)))
            flags |= BED;
        return flags;
    }

    record Heights(CraterSnapshot snapshot, int[] ground, int[] top, int[] water) {}

    Heights heights(double centerY) {
        int[] ground = new int[256], top = new int[256], water = new int[256];
        for (int i = 0; i < 256; i++) {
            int x = i & 15, z = i >> 4, y = tops[i];
            while (y >= bottom) {
                if (sections[(y - bottom) >> 4] == null) {
                    y = (y & ~15) - 1;
                    continue;
                }
                int flags = traits(x, y, z);
                if ((flags & NATURAL) != 0 || y < centerY && (flags & BED) != 0) {
                    if ((flags & DECK) == 0) break;
                    int below = y - 1;
                    while (below >= bottom && below >= y - 3 && (traits(x, below, z) & DECK) != 0) below--;
                    if (below < bottom || below < y - 3 || (traits(x, below, z) & AIR) == 0) break;
                    y = below;
                    continue;
                }
                y--;
            }
            ground[i] = y;
            int h = y;
            while (h < tops[i] && (traits(x, h + 1, z) & WATER) != 0) h++;
            water[i] = h - y;
            top[i] = tops[i];
        }
        return new Heights(this, ground, top, water);
    }
}
