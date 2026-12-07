package com.aeroseira.cbcstratagems.destruction;

import com.aeroseira.cbcstratagems.registry.ModConfigs;
import com.aeroseira.cbcstratagems.stratagem.StrikeImpactVfxPreset;
import java.util.SplittableRandom;
import javax.annotation.Nullable;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.phys.Vec3;

final class ConventionalDestruction implements StrikeDestructionTask {
    private static final double SUPER_HEAVY_OUTER_RATIO = 1.25;
    final double radius;
    private final int duration, startTick;
    private final BlastExposure entities;
    final BlastBlocks blocks;
    private final Vec3 center;
    private CanopySweep canopy;
    private final long seed;
    private int step = 1;
    private SurfaceWave shell;

    ConventionalDestruction(ServerLevel level, Vec3 center, StrikeImpactVfxPreset preset,
            @Nullable Entity direct, @Nullable Entity owner) {
        this.center = center;
        seed = level.random.nextLong();
        var random = new SplittableRandom(seed);
        boolean heavy = preset == StrikeImpactVfxPreset.HEAVY;
        double scale = ModConfigs.destructionRadiusMultiplier();
        radius = sampleCoreRadius(preset, random) * scale;
        duration = heavy ? 0 : 5;
        startTick = level.getServer().getTickCount();
        // Context for position-sensitive resistance and entity immunity hooks; it is never detonated.
        var context = new Explosion(level, direct, center.x, center.y, center.z, (float) radius, false,
                Explosion.BlockInteraction.DESTROY);
        blocks = new BlastBlocks(level, context, random, ModConfigs.destructionDropChance() * (heavy ? 1.5 : .5),
                heavy ? 48 : 64);
        entities = new BlastExposure(blocks, center, heavy ? radius * 2 : outerRadius(), radius,
                heavy ? ModConfigs.HEAVY_DAMAGE : ModConfigs.SUPER_HEAVY_DAMAGE, direct, owner);
    }

    static double sampleCoreRadius(StrikeImpactVfxPreset preset, SplittableRandom random) {
        return preset == StrikeImpactVfxPreset.HEAVY
                ? random.nextDouble(11.385, 13.455) : random.nextDouble(26.91, 31.05);
    }

    double outerRadius() {
        return duration == 0 ? radius : radius * SUPER_HEAVY_OUTER_RATIO;
    }

    int impact() {
        if (duration > 0) canopy = new CanopySweep(new IgnitionTerrain(blocks, center, outerRadius()));
        BlastParticles.detonate(blocks, center, radius, false);
        entities.hitShell(0, duration == 0 ? radius * 2 : radius);
        try (var drops = blocks.limitDrops()) {
            return new CraterExcavation(blocks, center, radius, seed).carve(canopy);
        }
    }

    @Override public boolean ready(int serverTick) { return serverTick - startTick >= step; }

    @Override public Work advance(int editLimit, int probeLimit) {
        if (shell == null) {
            double waveOuter = outerRadius();
            double span = waveOuter - radius;
            double inner = radius + span * (step - 1.0) / duration;
            double outer = radius + span * step / duration;
            entities.hitShell(inner, outer);
            shell = new SurfaceWave(canopy, center, radius, waveOuter, inner, outer, seed);
        }
        Work used;
        try (var drops = blocks.limitDrops()) {
            used = shell.advance(editLimit, probeLimit);
        }
        if (shell.finished()) {
            step++;
            shell = null;
        }
        return used;
    }

    @Override public void terrainBudget(long deadline, int waterBudget) { blocks.terrainDeadline = deadline; }

    @Override public void close() { if (canopy != null) canopy.terrain.close(); }

    @Override public boolean finished() { return step > duration; }
}
