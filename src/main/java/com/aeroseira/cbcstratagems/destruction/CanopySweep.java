package com.aeroseira.cbcstratagems.destruction;

import java.util.ArrayDeque;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

/** Follow an actual wave contact up one contiguous crown, charging each cell to the caller's budget. */
final class CanopySweep {
    final IgnitionTerrain terrain;
    private final ArrayDeque<BlockPos> coreContacts = new ArrayDeque<>();
    private final BlockPos.MutableBlockPos next = new BlockPos.MutableBlockPos();
    private double allowance;
    private boolean active;

    CanopySweep(IgnitionTerrain terrain) {
        this.terrain = terrain;
    }

    static boolean foliage(BlockState state) {
        return state.is(BlockTags.LEAVES) || state.is(Blocks.VINE) || state.is(BlockTags.CAVE_VINES)
                || state.is(Blocks.WEEPING_VINES) || state.is(Blocks.WEEPING_VINES_PLANT)
                || state.is(Blocks.TWISTING_VINES) || state.is(Blocks.TWISTING_VINES_PLANT);
    }

    void above(BlockPos contact, double allowance) {
        next.setWithOffset(contact, Direction.UP);
        this.allowance = allowance;
        active = true;
    }

    // Excavation commits many top faces at once. The first scheduled shell drains their crowns.
    void queueCoreContact(BlockPos contact, double allowance) {
        coreContacts.addLast(contact.immutable());
        this.allowance = allowance;
    }

    boolean pending() { return active || !coreContacts.isEmpty(); }

    BlockPos next() { return next; }

    void pause() { active = false; }

    /** Nuclear crown traversal. Consecutive edits enter the same section mask as the initiating contact. */
    StrikeDestructionTask.Work advance(RockColumns writer, ClearedBlocks cleared, int editsLeft, int probesLeft) {
        int edits = 0, probes = 0;
        var blocks = terrain.blocks;
        var chunk = terrain.chunk(next.getX(), next.getZ());
        if (chunk == null || blocks.level.isOutsideBuildHeight(next)
                || !blocks.hasLoadedNeighbors(next.getX(), next.getZ())) {
            active = false;
            return new StrikeDestructionTask.Work(0, 1);
        }
        int top = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, next.getX(), next.getZ());
        int end = Math.min(top, next.getY() | 15);
        while (active && probes < probesLeft && edits < editsLeft) {
            probes++;
            active = false;
            if (next.getY() > top) break;
            var original = terrain.getBlockState(next);
            boolean leaves = foliage(original);
            if (!leaves && !original.is(BlockTags.LOGS)) break;
            if (!RockColumns.vanilla(original) || !writer.canWrite(original)) writer.flush();
            var live = chunk.getBlockState(next);
            boolean gone = writer.queued(chunk, next.getX(), next.getY(), next.getZ()) || live.isAir();
            if (!gone && !terrain.matches(next, live, original)
                    || blocks.immune(original, next, original.getExplosionResistance(blocks.level, next, blocks.context))
                    || !terrain.rays.reaches(next, allowance)) break;
            if (leaves && !gone) {
                if (!writer.removeFragile(chunk, next, live, cleared)) break;
                edits++;
            }
            next.move(Direction.UP);
            active = true;
            if (next.getY() > end) break;
        }
        return new StrikeDestructionTask.Work(edits, probes);
    }

    boolean advance() {
        if (!active) above(coreContacts.removeFirst(), allowance);
        var blocks = terrain.blocks;
        var chunk = terrain.chunk(next.getX(), next.getZ());
        active = false;
        if (chunk == null || blocks.level.isOutsideBuildHeight(next)
                || !blocks.hasLoadedNeighbors(next.getX(), next.getZ())
                || next.getY() > chunk.getHeight(Heightmap.Types.WORLD_SURFACE, next.getX(), next.getZ())) return false;
        var original = terrain.getBlockState(next);
        boolean leaves = foliage(original);
        if (!(leaves || original.is(BlockTags.LOGS))) return false;
        var live = chunk.getBlockState(next);
        // Another front may already have removed part of this original run. An original air gap,
        // a replacement block or a ray shadow still ends it.
        if (!live.isAir() && !terrain.matches(next, live, original)
                || blocks.immune(original, next, original.getExplosionResistance(blocks.level, next, blocks.context))
                || !terrain.rays.reaches(next, allowance)) return false;
        boolean remove = leaves && !live.isAir();
        if (remove && !NuclearSurface.vaporize(blocks, next, live)) return false;
        next.move(Direction.UP);
        active = true;
        return remove;
    }
}
