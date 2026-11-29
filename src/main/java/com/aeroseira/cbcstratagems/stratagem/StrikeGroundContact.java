package com.aeroseira.cbcstratagems.stratagem;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

/** Collision surfaces in loaded chunks, sampled identically before excavation and on the client. */
public final class StrikeGroundContact {
    private StrikeGroundContact() {}

    public static double surface(Level level, int x, int z, int ceiling, BlockPos.MutableBlockPos pos) {
        var chunk = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
        if (chunk == null) return Double.NaN;
        return surface(level, chunk, x, z, ceiling, pos);
    }

    private static double surface(Level level, LevelChunk chunk, int x, int z, int ceiling, BlockPos.MutableBlockPos pos) {
        // NO_LEAVES is not in the chunk packet. Starting there on a fresh client can skip the entire column.
        int top = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
        for (int y = Math.min(ceiling, top); y >= level.getMinBuildHeight(); y--) {
            if (chunk.getSection(level.getSectionIndex(y)).hasOnlyAir()) {
                y &= ~15;
                continue;
            }
            var state = chunk.getBlockState(pos.set(x, y, z));
            var shape = state.getCollisionShape(level, pos);
            double solid = state.getBlock() instanceof LeavesBlock || shape.isEmpty()
                    ? 0 : shape.max(Direction.Axis.Y, .5, .5);
            double contact = Math.max(solid, state.getFluidState().getHeight(level, pos));
            if (contact > 0) return y + contact;
        }
        return Double.NaN;
    }

    /** Shortest gap to a supporting column, including the side of a slope at ignition height. */
    public static double clearance(Level level, Vec3 center, double maxReach) {
        if (!Double.isFinite(maxReach) || maxReach < 0) throw new IllegalArgumentException("Invalid ground sample reach");
        int x = Mth.floor(center.x), z = Mth.floor(center.z), y = Mth.floor(center.y);
        var pos = new BlockPos.MutableBlockPos();
        double floor = surface(level, x, z, y, pos);
        double best = Double.isFinite(floor) ? Math.max(0, center.y - floor) : Double.POSITIVE_INFINITY;
        if (best == 0) return 0;

        // Search loaded chunks in rings. A closer surface shrinks all subsequent bounds.
        int cx = x >> 4, cz = z >> 4;
        for (int ring = 0; ring <= 1 + Math.min(best, maxReach) / 16; ring++) {
            for (int dx = -ring; dx <= ring; dx++) {
                int step = Math.abs(dx) == ring ? 1 : 2 * ring;
                for (int dz = -ring; dz <= ring; dz += step) {
                    double candidate = chunkClearance(level, center, cx + dx, cz + dz, Math.min(best, maxReach), pos);
                    best = Math.min(best, candidate);
                    if (best == 0) return 0;
                }
            }
        }
        return best <= maxReach ? best : Double.POSITIVE_INFINITY;
    }

    private static double chunkClearance(Level level, Vec3 center, int cx, int cz, double limit,
            BlockPos.MutableBlockPos pos) {
        int left = cx << 4, north = cz << 4;
        double dx = gap(center.x, left, 16), dz = gap(center.z, north, 16);
        double chunkSq = dx * dx + dz * dz;
        if (chunkSq > limit * limit) return Double.POSITIVE_INFINITY;
        var chunk = level.getChunkSource().getChunkNow(cx, cz);
        if (chunk == null) return Double.POSITIVE_INFINITY;
        int highest = chunk.getHighestFilledSectionIndex();
        if (highest < 0) return Double.POSITIVE_INFINITY;
        // Allow collision shapes such as fences to extend above their block.
        int sectionTop = (chunk.getSectionYFromSectionIndex(highest) + 1) * 16 + 1;
        double minDrop = Math.max(0, center.y - sectionTop);
        if (chunkSq + minDrop * minDrop > limit * limit) return Double.POSITIVE_INFINITY;

        double nearest = Double.POSITIVE_INFINITY;
        int y = Mth.floor(center.y);
        int centerX = Mth.floor(center.x), centerZ = Mth.floor(center.z);
        for (int x = left; x < left + 16; x++) {
            double xGap = gap(center.x, x, 1);
            if (xGap > limit) continue;
            for (int z = north; z < north + 16; z++) {
                if (x == centerX && z == centerZ) continue;
                double zGap = gap(center.z, z, 1);
                double horizontalSq = xGap * xGap + zGap * zGap;
                if (horizontalSq > limit * limit) continue;
                int top = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
                double drop = Math.max(0, center.y - (top + 2.0));
                if (horizontalSq + drop * drop > limit * limit) continue;
                double floor = surface(level, chunk, x, z, y, pos);
                if (!Double.isFinite(floor)) continue;
                drop = Math.max(0, center.y - floor);
                nearest = Math.min(nearest, Math.sqrt(horizontalSq + drop * drop));
                limit = Math.min(limit, nearest);
            }
        }
        return nearest;
    }

    private static double gap(double coordinate, int start, int width) {
        return Math.max(0, Math.max(start - coordinate, coordinate - (start + width)));
    }
}
