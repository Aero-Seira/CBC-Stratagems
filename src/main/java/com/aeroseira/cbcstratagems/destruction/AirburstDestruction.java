package com.aeroseira.cbcstratagems.destruction;

import com.aeroseira.cbcstratagems.network.TacticalImpactPacket;
import com.aeroseira.cbcstratagems.network.TacticalImpactPacket.Kind;
import com.aeroseira.cbcstratagems.registry.ModConfigs;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

final class AirburstDestruction extends TacticalDestruction {
    private static final int MAX_DROP = 160;
    private static final int SAMPLES = 52;
    private final List<Vec3> entityHits = new ArrayList<>(12);

    private final Vec3 burst;
    private final double depth;

    AirburstDestruction(ServerLevel level, Vec3 center, Entity direct, Entity owner, boolean destructive) {
        super(level, center, direct, owner, ModConfigs.AIRBURST, destructive, false);
        burst = burstOrigin();
        depth = Math.clamp(burst.y - trace(burst, burst.add(0, -MAX_DROP, 0), null).y, 1, MAX_DROP);
    }

    private Vec3 burstOrigin() {
        var below = BlockPos.containing(center.add(0, -.15, 0));
        if (!loaded(below) || level.getBlockState(below).getCollisionShape(level, below).isEmpty()) return center;
        Vec3 start = center.add(0, .03, 0);
        var end = start.add(0, ModConfigs.BURST_LIFT.get(), 0);
        // Even a fragile ceiling limits how far the shell may lift.
        var hit = level.clip(new net.minecraft.world.level.ClipContext(start, end,
                net.minecraft.world.level.ClipContext.Block.COLLIDER, net.minecraft.world.level.ClipContext.Fluid.NONE,
                net.minecraft.world.phys.shapes.CollisionContext.empty()));
        return hit.getLocation().add(0, -.03, 0);
    }

    @Override double outerRadius() {
        return Math.min(3 * radius, radius + Math.max(0, depth - 12) * .42);
    }

    @Override int impact() {
        return impact(packet -> packet.send(level));
    }

    int impact(Consumer<TacticalImpactPacket> feedback) {
        double footprint = outerRadius();
        var blocks = new LinkedHashSet<BlockPos>();
        var sparks = new ArrayList<Vec3>(SAMPLES);
        int count = destructive ? Math.clamp((int)Math.ceil(Math.PI * footprint * footprint * .9), 64, 420) : SAMPLES;
        // At low altitude retain a continuous inner patch through fragile ground cover.
        int half = destructive && depth <= 12 ? Math.min(5, (int)(radius / 3)) : 0;
        int side = 2 * half + 1;
        int patch = half == 0 ? 0 : side * side;
        long contacts = 0;
        double phase = level.random.nextDouble() * Math.TAU;
        for (int i = 0; i < count; i++) {
            Vec3 column;
            if (i < patch) {
                column = burst.add(i % side - half, 0, i / side - half);
            } else {
                double angle = phase + i * 2.39996323;
                double r = Math.sqrt((i - patch + .5) / (count - patch)) * footprint;
                column = burst.add(Math.cos(angle) * r, 0, Math.sin(angle) * r);
            }
            // A central roof must not shorten rays going to the open street below.
            double groundY = trace(column, column.add(0, -MAX_DROP, 0), null).y;
            double minDrop = column.subtract(burst).horizontalDistance() * Math.max(1, depth - 1.5) / footprint;
            var end = new Vec3(column.x, Math.max(burst.y - MAX_DROP - .001,
                    Math.min(groundY - .15, burst.y - minDrop)), column.z);
            var hit = trace(burst, end, destructive ? blocks : null);
            if (i * SAMPLES / count != (i + 1) * SAMPLES / count) {
                if (!hit.equals(end) && loaded(BlockPos.containing(hit.add(end.subtract(burst).normalize().scale(.001)))))
                    contacts |= 1L << sparks.size();
                sparks.add(hit);
            }
        }

        long entityMask = 0;
        int edits = 0;
        if (destructive) {
            var area = new AABB(burst.add(-footprint, -MAX_DROP, -footprint), burst.add(footprint, 0, footprint));
            edits = apply(burst, footprint, blocks, area, entity -> {
                var aim = entity.getBoundingBox().getCenter();
                var offset = aim.subtract(burst);
                double reach = Math.min(footprint, -offset.y * footprint / Math.max(1, depth - 1.5));
                if (reach <= 0 || -offset.y > MAX_DROP || offset.horizontalDistanceSqr() > reach * reach) return 0;
                return trace(burst, aim, null).distanceToSqr(aim) < 1e-6 ? settings.damage().get() : 0;
            });
            long misses = ~contacts & ((1L << SAMPLES) - 1);
            long ground = contacts;
            for (var point : entityHits) {
                int index;
                if (misses != 0) {
                    index = Long.numberOfTrailingZeros(misses);
                    misses &= misses - 1;
                } else {
                    index = 63 - Long.numberOfLeadingZeros(ground);
                    ground &= ~(1L << index);
                }
                sparks.set(index, point);
                entityMask |= 1L << index;
                contacts |= 1L << index;
            }
        }
        feedback.accept(new TacticalImpactPacket(Kind.AIRBURST, burst, sparks, 0, contacts, entityMask, explosionSound));
        return edits;
    }

    @Override void onDamaged(Entity entity) {
        if (entityHits.size() < 12) entityHits.add(entity.getBoundingBox().getCenter());
    }
}
