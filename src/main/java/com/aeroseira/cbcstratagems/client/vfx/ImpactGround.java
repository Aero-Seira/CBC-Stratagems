package com.aeroseira.cbcstratagems.client.vfx;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** A small polar height field shared by the pressure front and the dust it lifts. */
final class ImpactGround {
    private static final int SECTORS = 32;
    private static final int BANDS = 6;
    private final double[] heights = new double[SECTORS * (BANDS + 1)];
    private final double radius;
    final boolean connected;

    ImpactGround(ClientLevel level, Entity viewer, Vec3 center, double radius) {
        this.radius = radius;
        var hit = level.clip(new ClipContext(center.add(0, 3, 0), center.add(0, -10, 0),
                ClipContext.Block.COLLIDER, ClipContext.Fluid.ANY, viewer));
        connected = hit.getType() != HitResult.Type.MISS;
        if (!connected) return;
        double base = hit.getLocation().y;
        for (int a = 0; a < SECTORS; a++) {
            double angle = 2 * Math.PI * a / SECTORS;
            for (int b = 0; b <= BANDS; b++) {
                double r = radius * b / BANDS;
                int x = Mth.floor(center.x + r * Math.cos(angle));
                int z = Mth.floor(center.z + r * Math.sin(angle));
                double y = base;
                if (b > 0 && level.hasChunk(x >> 4, z >> 4)) {
                    int surface = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
                    if (Math.abs(surface - base) <= 9) y = surface;
                }
                heights[a * (BANDS + 1) + b] = y - center.y;
            }
        }
    }

    double sweepHeight(ClientLevel level, Vec3 center, double angle, double distance) {
        // Trace only the few spokes that receive a wisp. Follow slopes, stop at cliffs or missing chunks.
        double dx = Math.cos(angle), dz = Math.sin(angle);
        double height = heights[0];
        int steps = Math.max(1, (int)Math.ceil(distance/8));
        for (int i = 1; i <= steps; i++) {
            double r = distance*i/steps;
            double next = surfaceHeight(level, center, dx*r, dz*r);
            if (!Double.isFinite(next) || Math.abs(next-height) > 9) return Double.NaN;
            height = next;
        }
        return height;
    }

    double surfaceHeight(ClientLevel level, Vec3 center, double dx, double dz) {
        int x = Mth.floor(center.x + dx), z = Mth.floor(center.z + dz);
        if (!level.hasChunk(x >> 4, z >> 4)) return Double.NaN;
        return level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - center.y;
    }

    double offset(double angle, double distance) {
        double sector = angle * (SECTORS / (2 * Math.PI));
        int index = Mth.floor(sector);
        int left = Math.floorMod(index, SECTORS) * (BANDS + 1);
        int right = Math.floorMod(index + 1, SECTORS) * (BANDS + 1);
        double band = Math.clamp(distance / radius, 0, 1) * BANDS;
        int b = Math.min((int) band, BANDS - 1);
        double y0 = Mth.lerp(band - b, heights[left+b], heights[left+b+1]);
        double y1 = Mth.lerp(band - b, heights[right+b], heights[right+b+1]);
        return Mth.lerp(sector - index, y0, y1);
    }
}
