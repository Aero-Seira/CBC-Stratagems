package com.aeroseira.cbcstratagems.destruction;

import com.aeroseira.cbcstratagems.registry.ModConfigs;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Ten interleaved groups of chunk columns, gated by the emission clock. */
final class FusionEmp {
    private final IntOpenHashSet shocked = new IntOpenHashSet();
    private final LongOpenHashSet disrupted = new LongOpenHashSet();
    private final BlastBlocks blocks;
    private final BlastSight sight;
    private final Vec3 center;
    private final double range;
    private final DamageSource damage;

    FusionEmp(BlastBlocks blocks, BlastSight sight, Vec3 center, double range, DamageSource damage) {
        this.blocks = blocks;
        this.sight = sight;
        this.center = center;
        this.range = range;
        this.damage = damage;
    }

    int pulse(int age, int editLimit) {
        if (age < 0 || age >= 10) return 0;
        double inner = range * .55;
        for (var entity : blocks.level.getEntitiesOfClass(LivingEntity.class, new AABB(center, center).inflate(inner))) {
            if (entity.isSpectator() || entity.ignoreExplosion(blocks.context) || shocked.contains(entity.getId())
                    || entity.getBoundingBox().getCenter().distanceToSqr(center) > inner * inner) continue;
            if (sight.visibility(entity.getBoundingBox()) > 0 && shocked.add(entity.getId())) entity.hurt(damage, (float) (ModConfigs.EMP_DAMAGE.get() * blocks.powerMultiplier));
        }
        int edits = 0;
        int cx = Mth.floor(center.x) >> 4, cz = Mth.floor(center.z) >> 4;
        int y0 = Math.max(Mth.floor(center.y - range), blocks.level.getMinBuildHeight());
        int y1 = Math.min(Mth.floor(center.y + range), blocks.level.getMaxBuildHeight() - 1);
        var pos = new BlockPos.MutableBlockPos();
        Vec3 origin = sight.surfaceOrigin();
        for (int z = Mth.floor(center.z - range) >> 4; z <= Mth.floor(center.z + range) >> 4; z++) {
            for (int x = Mth.floor(center.x - range) >> 4; x <= Mth.floor(center.x + range) >> 4; x++) {
                if (Math.floorMod(x - cx + 3 * (z - cz), 10) != age) continue;
                var chunk = blocks.level.getChunkSource().getChunkNow(x, z);
                if (chunk == null) continue;
                for (int sy = y0 >> 4; sy <= y1 >> 4; sy++) {
                    var section = chunk.getSection(blocks.level.getSectionIndexFromSectionY(sy));
                    if (section.hasOnlyAir() || !section.maybeHas(FusionEmp::electronic)) continue;
                    for (int y = Math.max(y0, sy*16); y <= Math.min(y1, sy*16 + 15); y++) {
                        for (int dz = 0; dz < 16; dz++) for (int dx = 0; dx < 16; dx++) {
                            if (edits >= editLimit) return edits;
                            var state = section.getBlockState(dx, y & 15, dz);
                            if (!electronic(state)) continue;
                            pos.set(x*16 + dx, y, z*16 + dz);
                            if (pos.distToCenterSqr(center) <= range*range && blocks.hasLoadedNeighbors(pos.getX(), pos.getZ())
                                    && sight.visibleSurface(pos, origin, blocks.level) && disrupted.add(pos.asLong())
                                    && NuclearSurface.vaporize(blocks, pos, state)) edits++;
                        }
                    }
                }
            }
        }
        return edits;
    }

    private static boolean electronic(BlockState state) {
        var b = state.getBlock();
        return b == Blocks.REDSTONE_WIRE || b == Blocks.REPEATER || b == Blocks.COMPARATOR || b == Blocks.REDSTONE_TORCH
                || b == Blocks.REDSTONE_WALL_TORCH || b == Blocks.REDSTONE_LAMP || b == Blocks.LEVER || b == Blocks.OBSERVER
                || b == Blocks.DAYLIGHT_DETECTOR || b == Blocks.SCULK_SENSOR || b == Blocks.CALIBRATED_SCULK_SENSOR
                || b == Blocks.TARGET || b == Blocks.TRIPWIRE_HOOK;
    }
}
