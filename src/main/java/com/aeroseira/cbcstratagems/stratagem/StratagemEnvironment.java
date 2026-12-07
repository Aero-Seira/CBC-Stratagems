package com.aeroseira.cbcstratagems.stratagem;

import java.util.HashSet;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

public final class StratagemEnvironment {
    private static final double SAMPLES_PER_BLOCK = 4.0D;

    private StratagemEnvironment() {
    }

    public static boolean hasOpenSky(ServerLevel level, BlockPos pos) {
        return !level.dimensionType().hasCeiling() && level.canSeeSky(pos);
    }

    public static boolean blocksCallerInput(ServerLevel level, BlockPos pos) {
        return level.dimensionType().hasCeiling() || isBelowSurface(level, pos);
    }

    public static boolean allowsExternalStrike(ServerLevel level) {
        return !level.dimensionType().hasCeiling();
    }

    public static boolean isBelowSurface(ServerLevel level, BlockPos pos) {
        int surfaceY = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, pos.getX(), pos.getZ());
        return !level.canSeeSky(pos) && surfaceY - pos.getY() > 8;
    }

    public static ObstructionResult validateObstructions(ServerLevel level, Vec3 target, StratagemFirePlan firePlan, float throwerYaw) {
        int worstSpan = 0;
        int strictestLimit = Integer.MAX_VALUE;

        for (StratagemFireEntry entry : firePlan.volleys()) {
            FirePath path = resolveFirePath(level, target, entry, throwerYaw);
            int span = path.obstructionBlocks();
            int limit = entry.trajectory().maxObstructionBlocks();
            worstSpan = Math.max(worstSpan, span);
            strictestLimit = Math.min(strictestLimit, limit);
            if (!path.terrainLoaded() || span > limit) {
                return new ObstructionResult(false, span, limit, path.terrainLoaded());
            }
        }

        return new ObstructionResult(true, worstSpan, strictestLimit == Integer.MAX_VALUE ? 0 : strictestLimit, true);
    }

    public static FirePath resolveFirePath(ServerLevel level, Vec3 target, StratagemFireEntry entry, float throwerYaw) {
        StratagemTrajectorySpec trajectory = entry.trajectory();
        StratagemLaunchSpec launch = entry.launch();
        if (trajectory.mode() == StratagemTrajectoryMode.FIXED) {
            return firePath(level, target, trajectory.fixedSpawnOffset(throwerYaw), launch.spawnHeight());
        }

        double maxByElevation = launch.spawnHeight() / Math.tan(Math.toRadians(trajectory.minElevationDegrees()));
        double searchRadius = Math.min(trajectory.searchRadius(), Math.max(0.0D, maxByElevation));
        int bearingSteps = Math.max(1, trajectory.bearingSteps());
        int radiusSteps = Math.max(1, trajectory.radiusSteps());
        if (searchRadius <= 0.0D) {
            return firePath(level, target, Vec3.ZERO, launch.spawnHeight());
        }

        FirePath best = null;
        for (int radiusIndex = 1; radiusIndex <= radiusSteps; radiusIndex++) {
            double radius = searchRadius * radiusIndex / radiusSteps;
            for (int bearingIndex = 0; bearingIndex < bearingSteps; bearingIndex++) {
                double radians = Math.PI * 2.0D * bearingIndex / bearingSteps;
                Vec3 offset = new Vec3(Math.sin(radians) * radius, 0.0D, -Math.cos(radians) * radius);
                FirePath candidate = firePath(level, target, offset, launch.spawnHeight());
                if (candidate.terrainLoaded() && (best == null || isBetterPath(candidate, best))) {
                    best = candidate;
                }
            }
        }

        return best == null ? FirePath.UNKNOWN : best;
    }

    private static FirePath firePath(ServerLevel level, Vec3 target, Vec3 horizontalOffset, int spawnHeight) {
        Vec3 firePoint = target.add(horizontalOffset).add(0.0D, spawnHeight, 0.0D);
        if (!loadedBetween(level, target, firePoint)) return FirePath.UNKNOWN;
        var blocks = new LoadedBlocks(level);
        int span = blockingBlockSpan(blocks, target.add(0.0D, 0.25D, 0.0D), firePoint);
        return blocks.missing ? FirePath.UNKNOWN : new FirePath(horizontalOffset, span, true);
    }

    private static boolean isBetterPath(FirePath candidate, FirePath current) {
        if (candidate.obstructionBlocks() != current.obstructionBlocks()) {
            return candidate.obstructionBlocks() < current.obstructionBlocks();
        }
        return candidate.horizontalOffset().lengthSqr() > current.horizontalOffset().lengthSqr();
    }

    private static int blockingBlockSpan(LoadedBlocks blocks, Vec3 from, Vec3 to) {
        double distance = from.distanceTo(to);
        int steps = Math.max(1, (int) Math.ceil(distance * SAMPLES_PER_BLOCK));
        Vec3 direction = to.subtract(from).normalize();
        Set<Long> visited = new HashSet<>();
        double firstObstruction = Double.MAX_VALUE;
        double lastObstruction = Double.NEGATIVE_INFINITY;

        for (int i = 1; i <= steps; i++) {
            double t = (double) i / (double) steps;
            BlockPos pos = BlockPos.containing(from.lerp(to, t));
            long packed = pos.asLong();
            if (!visited.add(packed)) {
                continue;
            }

            BlockState state = blocks.getBlockState(pos);
            boolean empty = state.isAir() || state.getCollisionShape(blocks, pos).isEmpty();
            if (blocks.missing) return 0;
            if (empty) {
                continue;
            }
            double progress = Vec3.atCenterOf(pos).subtract(from).dot(direction);
            firstObstruction = Math.min(firstObstruction, progress);
            lastObstruction = Math.max(lastObstruction, progress);
        }

        if (firstObstruction == Double.MAX_VALUE) {
            return 0;
        }
        return Math.max(1, (int) Math.ceil(lastObstruction - firstObstruction) + 1);
    }

    /** Walk chunk boundaries, including short crossings between obstruction samples. */
    public static boolean loadedBetween(ServerLevel level, Vec3 from, Vec3 to) {
        int x = Mth.floor(from.x) >> 4, z = Mth.floor(from.z) >> 4;
        int endX = Mth.floor(to.x) >> 4, endZ = Mth.floor(to.z) >> 4;
        int stepX = Integer.compare(endX, x), stepZ = Integer.compare(endZ, z);
        while (level.getChunkSource().getChunkNow(x, z) != null) {
            if (x == endX && z == endZ) return true;
            double tx = x == endX ? Double.POSITIVE_INFINITY
                    : ((x + (stepX > 0 ? 1 : 0)) * 16.0 - from.x) / (to.x - from.x);
            double tz = z == endZ ? Double.POSITIVE_INFINITY
                    : ((z + (stepZ > 0 ? 1 : 0)) * 16.0 - from.z) / (to.z - from.z);
            if (tx <= tz) x += stepX;
            if (tz <= tx) z += stepZ;
        }
        return false;
    }

    private static final class LoadedBlocks implements BlockGetter {
        private final ServerLevel level;
        private LevelChunk chunk;
        private boolean missing;

        LoadedBlocks(ServerLevel level) {
            this.level = level;
        }

        private LevelChunk chunk(BlockPos pos) {
            int x = pos.getX() >> 4, z = pos.getZ() >> 4;
            if (chunk == null || chunk.getPos().x != x || chunk.getPos().z != z) {
                chunk = level.getChunkSource().getChunkNow(x, z);
                if (chunk == null) missing = true;
            }
            return chunk;
        }

        @Override
        public BlockState getBlockState(BlockPos pos) {
            var loaded = chunk(pos);
            return loaded == null ? Blocks.AIR.defaultBlockState() : loaded.getBlockState(pos);
        }

        @Override
        public BlockEntity getBlockEntity(BlockPos pos) {
            var loaded = chunk(pos);
            return loaded == null ? null : loaded.getBlockEntity(pos, LevelChunk.EntityCreationType.CHECK);
        }

        @Override
        public FluidState getFluidState(BlockPos pos) {
            return getBlockState(pos).getFluidState();
        }

        @Override
        public int getHeight() {
            return level.getHeight();
        }

        @Override
        public int getMinBuildHeight() {
            return level.getMinBuildHeight();
        }
    }

    public record ObstructionResult(boolean clear, int obstructionBlocks, int maxObstructionBlocks, boolean terrainLoaded) {
    }

    public record FirePath(Vec3 horizontalOffset, int obstructionBlocks, boolean terrainLoaded) {
        private static final FirePath UNKNOWN = new FirePath(Vec3.ZERO, 0, false);
    }
}
