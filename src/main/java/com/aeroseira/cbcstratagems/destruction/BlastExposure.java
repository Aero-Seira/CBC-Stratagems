package com.aeroseira.cbcstratagems.destruction;

import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

final class BlastExposure {
    private final BlastBlocks blocks;
    private final Vec3 center;
    private final DamageSource damage;
    @Nullable private final Entity direct;
    private final double outerRadius, peak;
    private final IntOpenHashSet hit = new IntOpenHashSet();

    BlastExposure(BlastBlocks blocks, Vec3 center, double outerRadius, double peak,
            @Nullable Entity direct, @Nullable Entity owner) {
        this.blocks = blocks;
        this.center = center;
        this.outerRadius = outerRadius;
        this.peak = peak;
        this.direct = direct;
        this.damage = blocks.level.damageSources().explosion(direct, owner);
    }

    void hitShell(double inner, double outer) {
        var area = new AABB(center, center).inflate(outer);
        for (Entity entity : blocks.level.getEntities(direct, area)) {
            if (entity instanceof ItemEntity || entity.isSpectator() || entity.ignoreExplosion(blocks.context)
                    || hit.contains(entity.getId())) continue;
            AABB box = entity.getBoundingBox();
            Vec3 offset = box.getCenter().subtract(center);
            double distance = offset.length();
            if (distance > outer || (inner > 0 && distance <= inner)) continue;
            hit.add(entity.getId());
            double falloff = 1 - distance / outerRadius;
            double exposure = .3 + .7 * visibility(box);
            entity.hurt(damage, (float) (peak * falloff * falloff * exposure));
            if (entity instanceof Player player && player.getAbilities().flying && player.getAbilities().instabuild) continue;
            Vec3 away = new Vec3(offset.x, 0, offset.z).normalize();
            double impulse = falloff * exposure;
            entity.push(away.x * 2.6 * impulse, (inner == 0 ? 1.0 : .4) * impulse, away.z * 2.6 * impulse);
            entity.hurtMarked = true;
        }
    }

    private double visibility(AABB box) {
        Vec3 mid = box.getCenter();
        double x = box.getXsize() * .38, y = box.getYsize() * .38, z = box.getZsize() * .38;
        var source = BlockPos.containing(center);
        var sourceChunk = blocks.chunk(source.getX(), source.getZ());
        if (sourceChunk == null) return 0;
        Vec3 surface = surfaceOrigin(source, sourceChunk);
        int clear = 0;
        for (Vec3 sample : new Vec3[]{mid, mid.add(x, y, z), mid.add(-x, y, -z),
                mid.add(-x, -y, z), mid.add(x, -y, -z)}) {
            Vec3 origin = sample.y >= surface.y ? surface : center;
            if (BlockGetter.traverseBlocks(origin, sample, blocks, (world, pos) -> {
                var chunk = world.chunk(pos.getX(), pos.getZ());
                if (chunk == null) return Boolean.FALSE;
                var state = chunk.getBlockState(pos);
                if (state.isAir()) return null;
                var shape = state.getCollisionShape(world.level, pos);
                var hit = shape.clip(origin, sample, pos);
                if (hit == null || (pos.equals(source) && hit.isInside())) return null;
                return Boolean.FALSE;
            }, world -> true)) clear++;
        }
        return clear / 5.0;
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
