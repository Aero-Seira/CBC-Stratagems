package com.aeroseira.cbcstratagems.destruction;

import com.aeroseira.cbcstratagems.registry.ModConfigs;
import java.util.function.Consumer;
import net.minecraft.core.Direction;
import net.minecraft.world.level.GameRules;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BushBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/** Resumable ignition-surface scan. Each column and each line of sight reads the same terrain version. */
final class ThermalFlash {
    private final IgnitionTerrain view;
    private final BlastSight sight;
    private final Vec3 origin, center;
    private final int x0, x1, z1;
    private final double range, surfaceBreakout;
    private int x, z;
    private int y, bottom;
    private boolean column;
    private Consumer<BlockPos> candidate;
    private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();

    ThermalFlash(IgnitionTerrain view, BlastSight sight, Vec3 center, double range) {
        this(view, sight, center, range, 1);
    }

    ThermalFlash(IgnitionTerrain view, BlastSight sight, Vec3 center, double range, double surfaceBreakout) {
        this.view = view;
        this.sight = sight;
        this.center = center;
        this.range = range;
        this.surfaceBreakout = surfaceBreakout;
        origin = sight.surfaceOrigin();
        x = x0 = Mth.floor(center.x - range);
        x1 = Mth.floor(center.x + range);
        z = Mth.floor(center.z - range);
        z1 = Mth.floor(center.z + range);
    }

    void collectSurfaces(Consumer<BlockPos> collector) {
        candidate = collector;
    }

    static boolean evaporates(BlockState state) {
        return state.is(BlockTags.ICE)
                || state.is(Blocks.SNOW)
                || state.is(Blocks.SNOW_BLOCK)
                || state.is(Blocks.POWDER_SNOW)
                || state.is(BlockTags.LEAVES)
                || state.is(Blocks.VINE)
                || state.is(BlockTags.CAVE_VINES)
                || state.getBlock() instanceof BushBlock;
    }

    double dose(BlockPos p) {
        if (range == 0) return 0;
        double fraction = Math.sqrt(p.distToCenterSqr(center)) / range;
        if (fraction >= 1 || !sight.visibleSurface(p, origin, view)) return 0;
        return .48 * surfaceBreakout * (1 - CraterProfile.smooth(fraction));
    }

    StrikeDestructionTask.Work advance(int editLimit, int probeLimit) {
        int edits = 0, probes = 0;
        var blocks = view.blocks;
        boolean alterMaterials = ModConfigs.ALTER_BLOCK_MATERIALS.get();
        while (!finished() && edits < editLimit && probes < probeLimit) {
            if ((probes & 15) == 0 && System.nanoTime() >= blocks.terrainDeadline) break;
            var chunk = blocks.chunk(x, z);
            probes++;
            if (chunk != null && blocks.hasLoadedNeighbors(x, z)) {
                if (!column) {
                    y = view.top(chunk, x, z);
                    bottom = y;
                    if (candidate != null
                            && y >= view.getMinBuildHeight()
                            && Math.hypot(x + .5 - center.x, z + .5 - center.z) < range * .82) {
                        // Visit exposed vertical strata as well as the original column top.
                        for (var face : net.minecraft.core.Direction.Plane.HORIZONTAL) {
                            int nx = x + face.getStepX(), nz = z + face.getStepZ();
                            var neighbor = blocks.chunk(nx, nz);
                            if (neighbor != null) bottom = Math.min(bottom, view.top(neighbor, nx, nz) + 1);
                        }
                    }
                    bottom = Math.max(bottom, Math.max(view.getMinBuildHeight(), Mth.floor(center.y - range)));
                    column = true;
                }
                pos.set(x, y, z);
                var state = view.getBlockState(pos);
                var live = chunk.getBlockState(pos);
                if (evaporates(state)
                        && view.matches(pos, live, state)
                        && dose(pos) > 0
                        && !blocks.immune(state, pos, state.getExplosionResistance(blocks.level, pos, blocks.context))
                        && NuclearSurface.vaporize(blocks, pos, live)) edits++;
                else if (state.isFlammable(view, pos, Direction.UP)
                        && live == state
                        && blocks.level.getGameRules().getBoolean(GameRules.RULE_DOFIRETICK)
                        && dose(pos) >= .18) {
                    var above = pos.above();
                    if (!blocks.level.isOutsideBuildHeight(above) && view.getBlockState(above).isAir()
                            && chunk.getBlockState(above).isAir()
                            && Blocks.FIRE.defaultBlockState().canSurvive(blocks.level, above)
                            && blocks.replace(above, Blocks.FIRE.defaultBlockState())) edits++;
                } else if (alterMaterials && candidate != null
                        && NuclearSurface.geology(state)
                        && pos.distToCenterSqr(center) < range * range * .70) candidate.accept(pos);
                if (--y >= bottom) continue;
            }
            column = false;
            if (chunk == null) x |= 15;
            if (++x > x1) {
                x = x0;
                z++;
            }
        }
        return new StrikeDestructionTask.Work(edits, probes);
    }

    boolean finished() {
        return range == 0 || z > z1;
    }
}
