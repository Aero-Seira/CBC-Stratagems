package com.aeroseira.cbcstratagems.destruction;

import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.BaseTorchBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BushBlock;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.Tags;

/** Resumable surface-column scan for a spherical shell, including its upper and lower caps. */
final class SurfaceWave {
    private final BlastBlocks blocks;
    private final Vec3 center;
    private final double radius, inner, outer;
    private final int lastZ;
    private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
    private int z, x, lastX, y, bottom;
    private boolean scanning, done;
    private double horizontalSqr;

    SurfaceWave(BlastBlocks blocks, Vec3 center, double radius, double inner, double outer) {
        this.blocks = blocks;
        this.center = center;
        this.radius = radius;
        this.inner = inner;
        this.outer = outer;
        this.z = Mth.ceil(center.z - .5 - outer);
        this.lastZ = Mth.floor(center.z - .5 + outer);
        startRow();
    }

    private void startRow() {
        double dz = z + .5 - center.z;
        double span = Math.sqrt(Math.max(0, outer * outer - dz * dz));
        x = Mth.ceil(center.x - .5 - span);
        lastX = Mth.floor(center.x - .5 + span);
    }

    StrikeDestructionTask.Work advance(int editLimit, int probeLimit) {
        int probes = 0;
        int edits = 0;
        while (!done && probes < probeLimit && edits < editLimit) {
            probes++;
            if (scanning) {
                if (inspect()) edits++;
                if (--y < bottom) {
                    scanning = false;
                    x++;
                }
                continue;
            }
            if (x > lastX) {
                if (++z > lastZ) done = true;
                else startRow();
                continue;
            }
            startColumn();
            if (!scanning) x++;
        }
        return new StrikeDestructionTask.Work(edits, probes);
    }

    private void startColumn() {
        var chunk = blocks.chunk(x, z);
        if (chunk == null || !blocks.hasLoadedNeighbors(x, z)) return;
        double dx = x + .5 - center.x, dz = z + .5 - center.z;
        horizontalSqr = dx * dx + dz * dz;
        double extent = Math.sqrt(Math.max(0, outer * outer - horizontalSqr));
        int surface = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
        int top = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, x, z);
        y = Math.min(top, Mth.floor(center.y - .5 + extent));
        bottom = Math.max(blocks.level.getMinBuildHeight(), Mth.ceil(center.y - .5 - extent));
        if (y < bottom) return;
        // Only natural ground can stop the lower hemisphere. A roof may raise both heightmaps.
        if (naturalTerrain(chunk.getBlockState(pos.set(x, surface, z)))) {
            bottom = Math.max(bottom, surface - 2);
        } else if (surface > y) {
            // Look for ground beneath a roof above the shell before visiting any buried cells.
            y = surface;
        }

        // Drop the inner vertical interval when there is no lower cap to visit. Otherwise scan
        // through it for natural terrain so that the lower cap cannot reopen a buried cave.
        if (horizontalSqr <= inner * inner) {
            double gap = Math.sqrt(inner * inner - horizontalSqr);
            if (bottom + .5 >= center.y - gap) bottom = Math.max(bottom, Mth.floor(center.y - .5 + gap) + 1);
        }
        scanning = y >= bottom;
    }

    private boolean inspect() {
        pos.set(x, y, z);
        // A column can resume in a later tick after its chunk has unloaded.
        var chunk = blocks.chunk(x, z);
        if (chunk == null || !blocks.hasLoadedNeighbors(x, z)) {
            bottom = y;
            return false;
        }
        if (chunk.getSection(blocks.level.getSectionIndex(y)).hasOnlyAir()) {
            y &= ~15; // advance() moves to the previous section on its next probe
            return false;
        }
        BlockState state = chunk.getBlockState(pos);
        if (state.isAir()) return false;
        if (naturalTerrain(state)) {
            bottom = Math.max(bottom, y - 2);
            return false;
        }
        double dy = y + .5 - center.y;
        double distance = Math.sqrt(horizontalSqr + dy * dy);
        if (distance <= inner || distance > outer) return false;
        distance /= radius;
        float resistance = state.getExplosionResistance(blocks.level, pos, blocks.context);
        if (blocks.immune(state, pos, resistance)) return false;
        double chance;
        if (fragile(state)) {
            double t = Mth.clamp((distance - 1.25) / .75, 0, 1);
            chance = 1 - t * t * (3 - 2 * t);
        } else if (distance < 1.45 && weakStructure(state, resistance)) {
            chance = .9 * (1.45 - distance) / .45;
        } else return false;
        if (blocks.random.nextDouble() < chance && blocks.clear(pos, state)) {
            for (var face : BlastBlocks.FACES) blocks.notifyFace(pos, face);
            return true;
        }
        return false;
    }

    private static boolean naturalTerrain(BlockState state) {
        return state.is(BlockTags.BASE_STONE_OVERWORLD) || state.is(BlockTags.BASE_STONE_NETHER)
                || state.is(BlockTags.DIRT) || state.is(BlockTags.SAND) || state.is(Blocks.GRAVEL);
    }

    private static boolean fragile(BlockState state) {
        Block block = state.getBlock();
        return state.is(Tags.Blocks.GLASS_BLOCKS) || state.is(Tags.Blocks.GLASS_PANES) || state.is(BlockTags.ICE)
                || state.is(BlockTags.LEAVES) || state.is(BlockTags.FLOWERS) || state.is(BlockTags.CROPS)
                || state.is(BlockTags.CAVE_VINES) || state.is(Blocks.VINE) || state.is(Blocks.SNOW)
                || state.is(Blocks.WEEPING_VINES) || state.is(Blocks.WEEPING_VINES_PLANT)
                || state.is(Blocks.TWISTING_VINES) || state.is(Blocks.TWISTING_VINES_PLANT)
                || (block instanceof BushBlock && !state.is(BlockTags.SAPLINGS))
                || block instanceof LanternBlock || block instanceof BaseTorchBlock;
    }

    private boolean weakStructure(BlockState state, float resistance) {
        return state.is(BlockTags.SAPLINGS) || state.is(BlockTags.FENCES) || state.is(Tags.Blocks.FENCE_GATES) || state.is(BlockTags.WOODEN_DOORS)
                || state.is(BlockTags.WOODEN_TRAPDOORS) || state.is(BlockTags.BANNERS) || state.is(BlockTags.WOOL_CARPETS)
                || state.is(Blocks.HAY_BLOCK) || (resistance < 1 && state.getFluidState().isEmpty()
                && !state.isCollisionShapeFullBlock(blocks.level, pos));
    }

    boolean finished() { return done; }
}
