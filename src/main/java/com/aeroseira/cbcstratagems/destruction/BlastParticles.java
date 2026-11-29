package com.aeroseira.cbcstratagems.destruction;

import com.aeroseira.cbcstratagems.stratagem.StrikeWaveMath;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.util.Mth;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

/** Vanilla long-distance packets also reach observers standing outside the destructive front. */
final class BlastParticles {
    private BlastParticles() {}

    static void detonate(BlastBlocks blocks, Vec3 center, double radius, boolean nuclear) {
        send(blocks, ParticleTypes.EXPLOSION_EMITTER, center.x, center.y + 1, center.z, nuclear ? 5 : 1, nuclear ? 3 : 0);
        send(blocks, ParticleTypes.EXPLOSION, center.x, center.y + 1, center.z, nuclear ? 18 : 5, nuclear ? 4 : 1.2);
        if (!nuclear) {
            double lip = radius * .8;
            ring(blocks, null, center, lip, radius, Double.POSITIVE_INFINITY, 0,
                    Math.max(6, Mth.ceil(2 * Math.PI * lip / 15)));
        }
    }

    static void front(IgnitionTerrain terrain, Vec3 center, double radius, double range, double front, double phase) {
        ring(terrain.blocks, terrain, center, radius, range, front, phase,
                4 * Mth.clamp(Mth.ceil(2 * Math.PI * radius / 60), 2, 5));
    }

    private static void ring(BlastBlocks blocks, IgnitionTerrain terrain, Vec3 center,
                             double radius, double range, double front, double phase, int sites) {
        for (int i = 0; i < sites; i++) {
            double angle = (i + phase) * (2 * Math.PI / sites);
            double dx = Math.cos(angle), dz = Math.sin(angle);
            double x = center.x + radius * dx, z = center.z + radius * dz;
            // Sample the leading lip. Rounding a thin annulus inward can put a burst on the
            // floor of the trench opened by the previous ring.
            int groundX = Mth.floor(terrain == null ? x + .71 * dx : x), groundZ = Mth.floor(terrain == null ? z + .71 * dz : z);
            var chunk = blocks.chunk(groundX, groundZ);
            if (chunk == null) continue;
            int y = terrain == null ? chunk.getHeight(Heightmap.Types.WORLD_SURFACE, groundX, groundZ)
                    : terrain.top(chunk, groundX, groundZ);
            if (blocks.level.isOutsideBuildHeight(y) || blocks.chunk(Mth.floor(x), Mth.floor(z)) == null) continue;
            double distance = Math.hypot(radius, y + .5 - center.y);
            if (distance >= range || distance > front) continue;
            double power = terrain == null ? 1 : StrikeWaveMath.sustainedPower(distance / range);
            var type = power >= .15 && (i & 1) == 0 ? ParticleTypes.EXPLOSION_EMITTER : ParticleTypes.EXPLOSION;
            send(blocks, type, x, y + 1.4, z, terrain != null && type == ParticleTypes.EXPLOSION ? 3 : 1, 0);
        }
    }

    private static void send(BlastBlocks blocks, SimpleParticleType type, double x, double y, double z, int count, double spread) {
        for (var player : blocks.level.players()) {
            blocks.level.sendParticles(player, type, true, x, y, z, count, spread, spread * .5, spread, 0);
        }
    }
}
