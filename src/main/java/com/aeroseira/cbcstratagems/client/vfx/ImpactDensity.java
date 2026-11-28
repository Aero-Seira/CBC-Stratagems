package com.aeroseira.cbcstratagems.client.vfx;

import it.unimi.dsi.fastutil.longs.Long2FloatOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;

/** Local billboard coverage, rebuilt once per tick from live puffs, including retired emitters' wakes. */
final class ImpactDensity {
    private static final int CELL = 8;
    private final Long2FloatOpenHashMap cells = new Long2FloatOpenHashMap();

    void clear() {
        cells.clear();
    }

    void deposit(double x, double y, double z, float radius, float opacity) {
        float area = Math.min(1, 2 * radius * radius / (CELL * CELL)) * opacity;
        if (area <= 0) return;
        x /= CELL;
        y /= CELL;
        z /= CELL;
        int i = Mth.floor(x), j = Mth.floor(y), k = Mth.floor(z);
        float u = (float)(x-i), v = (float)(y-j), w = (float)(z-k);
        for (int dz = 0; dz < 2; dz++) {
            for (int dx = 0; dx < 2; dx++) {
                float weight = area * (dx == 0 ? 1-u : u) * (dz == 0 ? 1-w : w);
                cells.addTo(BlockPos.asLong(i+dx, j, k+dz), weight * (1-v));
                cells.addTo(BlockPos.asLong(i+dx, j+1, k+dz), weight * v);
            }
        }
    }

    private float column(int i, int j, int k, float v) {
        return Mth.lerp(v, cells.get(BlockPos.asLong(i,j,k)), cells.get(BlockPos.asLong(i,j+1,k)));
    }

    void sample(ImpactParticle puff, double x, double y, double z) {
        x /= CELL;
        y /= CELL;
        z /= CELL;
        int i = Mth.floor(x), j = Mth.floor(y), k = Mth.floor(z);
        float u = (float)(x-i), v = (float)(y-j), w = (float)(z-k);
        float a = column(i,j,k,v), b = column(i+1,j,k,v);
        float c = column(i,j,k+1,v), d = column(i+1,j,k+1,v);
        float front = Mth.lerp(u, a, b), back = Mth.lerp(u, c, d);
        // The negative horizontal gradient points toward thinner air.
        puff.disperse(Mth.lerp(w, front, back), Mth.lerp(w, a-b, c-d), front-back);
    }
}
