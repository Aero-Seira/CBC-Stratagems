package com.aeroseira.cbcstratagems.destruction;

import com.aeroseira.cbcstratagems.network.TacticalImpactPacket.Kind;
import com.aeroseira.cbcstratagems.registry.ModConfigs;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;
import java.util.Random;
import net.minecraft.core.Direction;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

final class ClusterDestruction extends TacticalDestruction {
    private record Drop(Vec3 position, int delay) {}

    private final List<Drop> drops = new ArrayList<>();
    private final int start;
    private int index;
    private final double splash = ModConfigs.BOMBLET_RADIUS.get();
    private final List<BlockPos> exposed = new ArrayList<>();
    private Iterator<BlockPos> scan, approved;
    private Vec3 point;
    private AABB area;

    ClusterDestruction(ServerLevel level, Vec3 center, Entity direct, Entity owner, boolean destructive) {
        super(level, center, direct, owner, ModConfigs.CLUSTER, destructive, false);
        start = level.getServer().getTickCount();
        int count = ModConfigs.BOMBLET_COUNT.get();
        // Jitter equal-area bands independently so even small carpets cover the centre and the rim.
        int bands = Math.max(1, (int)Math.round(Math.sqrt(count / 2.5)));
        for (int band = 0; band < bands; band++) {
            double inner = band / (double)bands, outer = (band + 1.0) / bands;
            int slots = (int)Math.round(count * outer * outer) - drops.size();
            double phase = level.random.nextDouble() * Math.TAU;
            for (int i = 0; i < slots; i++) {
                double angle = phase + Math.TAU * (i + .7 * level.random.nextDouble()) / slots;
                double r = radius * Math.sqrt(inner * inner + (outer * outer - inner * inner)
                        * (.15 + .7 * level.random.nextDouble()));
                // Keep one jittered inner burst close enough to cover the carrier's ground contact.
                if (band == 0 && i == 0) r *= .25;
                drops.add(new Drop(center.add(Math.cos(angle) * r, 0, Math.sin(angle) * r),
                        1 + level.random.nextInt(5)));
            }
        }
        Collections.shuffle(drops, new Random(level.random.nextLong()));
        drops.sort(Comparator.comparingInt(Drop::delay));
    }

    private Vec3 surface(Vec3 point) {
        var column = BlockPos.containing(point);
        for (int y = Math.min(level.getMaxBuildHeight()-1, column.getY()+4);
                y >= Math.max(level.getMinBuildHeight(), column.getY()-48); y--) {
            var pos = new BlockPos(column.getX(), y, column.getZ());
            if (!loaded(pos)) break;
            var state = level.getBlockState(pos);
            if (!state.isAir()) {
                var shape = state.getCollisionShape(level, pos);
                if (!shape.isEmpty()) return new Vec3(point.x, y + shape.max(Direction.Axis.Y), point.z);
            }
        }
        return point;
    }

    @Override int impact() {
        fx(Kind.DISPERSION, center, drops.stream().map(drop -> surface(drop.position)).toList(), 0);
        if (!destructive) {
            for (; index < drops.size(); index++) fx(Kind.BOMBLET, surface(drops.get(index).position), List.of(), drops.get(index).delay);
        }
        return 0;
    }

    @Override public boolean ready(int tick) { return !finished() && tick - start >= drops.get(index).delay; }
    @Override public boolean finished() { return index == drops.size(); }
    @Override public Work advance(int editLimit, int probeLimit) {
        int edits = 0, probes = 0;
        while (ready(level.getServer().getTickCount()) && edits < editLimit && probes < probeLimit) {
            var work = advanceDrop(editLimit - edits, probeLimit - probes);
            edits += work.edits();
            probes += work.probes();
        }
        return new Work(edits, probes);
    }

    private Work advanceDrop(int editLimit, int probeLimit) {
        if (scan == null && approved == null) {
            point = surface(drops.get(index).position);
            area = new AABB(point, point).inflate(splash);
            scan = settings.breakBlocks().get()
                    ? BlockPos.betweenClosed(BlockPos.containing(area.minX, area.minY, area.minZ),
                            BlockPos.containing(area.maxX, area.maxY, area.maxZ)).iterator()
                    : Collections.emptyIterator();
        }
        int probes = 0, edits = 0;
        if (scan != null) {
            while (scan.hasNext() && probes < probeLimit) {
                var pos = scan.next();
                probes++;
                if (pos.getCenter().distanceToSqr(point) <= splash * splash && loaded(pos)
                        && eligible(pos, level.getBlockState(pos))) exposed.add(pos.immutable());
            }
            if (scan.hasNext()) return new Work(0, probes);
            fx(Kind.BOMBLET, point, List.of(), 0);
            approved = filterAndDamage(point, splash, exposed, area, e -> e.getBoundingBox().distanceToSqr(point)
                    <= splash * splash ? settings.damage().get() : 0).iterator();
            exposed.clear();
            scan = null;
        }
        while (approved.hasNext() && edits < editLimit && probes < probeLimit) {
            probes++;
            if (remove(approved.next())) edits++;
        }
        if (!approved.hasNext()) {
            approved = null;
            index++;
        }
        return new Work(edits, Math.max(1, probes));
    }
}
