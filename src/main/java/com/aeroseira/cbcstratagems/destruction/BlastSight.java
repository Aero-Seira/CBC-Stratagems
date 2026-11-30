package com.aeroseira.cbcstratagems.destruction;

import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Five collision-shape sight lines and the exposed-face origin used by both destruction profiles. */
final class BlastSight {
    private final BlastBlocks blocks;
    private final Vec3 center;
    @Nullable private final Vec3 vent;

    BlastSight(BlastBlocks blocks, Vec3 center) {
        this(blocks, center, null);
    }

    BlastSight(BlastBlocks blocks, Vec3 center, @Nullable Vec3 vent) {
        this.blocks = blocks;
        this.center = center;
        this.vent = vent;
    }

    double blastExposure(AABB box) {
        return blocks.entityShielding ? visibility(box) : 1;
    }

    double visibility(AABB box) {
        Vec3 mid = box.getCenter();
        double x = box.getXsize() * .38, y = box.getYsize() * .38, z = box.getZsize() * .38;
        var source = BlockPos.containing(center);
        var sourceChunk = blocks.chunk(source.getX(), source.getZ());
        if (sourceChunk == null) return 0;
        Vec3 surface = vent != null ? vent : surfaceOrigin(source, sourceChunk);
        int clear = 0;
        for (Vec3 sample : new Vec3[]{mid, mid.add(x, y, z), mid.add(-x, y, -z),
                mid.add(-x, -y, z), mid.add(x, -y, -z)}) {
            if (clearLine(sample, source, surface, null, blocks.level)) clear++;
        }
        return clear / 5.0;
    }

    boolean visibleSurface(BlockPos target, Vec3 surface, BlockGetter terrain) {
        var chunk = blocks.chunk(target.getX(), target.getZ());
        if (chunk == null) return false;
        var state = terrain == blocks.level ? chunk.getBlockState(target) : terrain.getBlockState(target);
        var shape = state.getShape(terrain, target);
        var bounds = shape.isEmpty() ? new AABB(target) : shape.bounds().move(target);
        Vec3 middle = bounds.getCenter();
        var source = BlockPos.containing(center);
        return clearLine(middle, source, surface, target, terrain)
                || clearLine(new Vec3(middle.x, bounds.maxY + .00002, middle.z), source, surface, target, terrain);
    }

    Vec3 surfaceOrigin() {
        if (vent != null) return vent;
        var source = BlockPos.containing(center);
        var chunk = blocks.chunk(source.getX(), source.getZ());
        return chunk == null ? center : surfaceOrigin(source, chunk);
    }

    private boolean clearLine(Vec3 sample, BlockPos source, Vec3 surface, @Nullable BlockPos target, BlockGetter terrain) {
        Vec3 origin = vent != null || sample.y >= surface.y ? surface : center;
        return BlockGetter.traverseBlocks(origin, sample, blocks, (world, pos) -> {
            var chunk = world.chunk(pos.getX(), pos.getZ());
            if (chunk == null) return Boolean.FALSE;
            if (pos.equals(target)) return null;
            var state = terrain == blocks.level ? chunk.getBlockState(pos) : terrain.getBlockState(pos);
            if (state.isAir()) return null;
            var shape = state.getCollisionShape(terrain, pos);
            var hit = shape.clip(origin, sample, pos);
            if (hit == null || (vent == null && pos.equals(source) && hit.isInside())) return null;
            return Boolean.FALSE;
        }, world -> true);
    }

    // A grazing sight ray from an embedded fuze would hit each successive floor voxel.
    // Lift the start to the exposed collision surface at the fuze's X/Z, including partial blocks.
    private Vec3 surfaceOrigin(BlockPos source, LevelChunk chunk) {
        var shape = chunk.getBlockState(source).getCollisionShape(blocks.level, source);
        var hit = shape.clip(center, center.add(0, 1, 0), source);
        if (hit == null || !hit.isInside()) return center;
        double height = shape.max(Direction.Axis.Y, center.z - source.getZ(), center.x - source.getX());
        if (height > 1) return center;
        if (height == 1) {
            var above = source.above();
            if (!chunk.getBlockState(above).getCollisionShape(blocks.level, above).isEmpty()) return center;
        }
        return new Vec3(center.x, source.getY() + height + .00001, center.z);
    }
}
