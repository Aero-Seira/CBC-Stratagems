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
    final double radius;
    private final int duration, startTick;
    private final BlastExposure entities;
    private final BlastBlocks blocks;
    private final Vec3 center;
    private int step = 1;
    private SurfaceWave shell;

    ConventionalDestruction(ServerLevel level, Vec3 center, StrikeImpactVfxPreset preset,
            @Nullable Entity direct, @Nullable Entity owner) {
        this.center = center;
        var random = new SplittableRandom(level.random.nextLong());
        boolean heavy = preset == StrikeImpactVfxPreset.HEAVY;
        double scale = ModConfigs.destructionRadiusMultiplier();
        radius = (heavy ? random.nextDouble(11, 13) : random.nextDouble(21, 25)) * scale;
        duration = heavy ? 5 : 10;
        startTick = level.getServer().getTickCount();
        // Context for position-sensitive resistance and entity immunity hooks; it is never detonated.
        var context = new Explosion(level, direct, center.x, center.y, center.z, (float) radius, false,
                Explosion.BlockInteraction.DESTROY);
        blocks = new BlastBlocks(level, context, random, ModConfigs.destructionDropChance() * (heavy ? 1.5 : .5),
                heavy ? 48 : 64);
        entities = new BlastExposure(blocks, center, radius * 2, heavy ? 50 : 160, direct, owner);
    }

    int impact() {
        entities.hitShell(0, radius);
        try (var drops = blocks.limitDrops()) {
            return new CraterExcavation(blocks, center, radius).carve();
        }
    }

    @Override public boolean ready(int serverTick) { return serverTick - startTick >= step; }

    @Override public Work advance(int editLimit, int probeLimit) {
        if (shell == null) {
            double inner = radius * (1 + (step - 1.0) / duration);
            double outer = radius * (1 + (double) step / duration);
            entities.hitShell(inner, outer);
            shell = new SurfaceWave(blocks, center, radius, inner, outer);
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

    @Override public boolean finished() { return step > duration; }
}
