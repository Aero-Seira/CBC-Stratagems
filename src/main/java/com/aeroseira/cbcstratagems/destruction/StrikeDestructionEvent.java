package com.aeroseira.cbcstratagems.destruction;

import com.aeroseira.cbcstratagems.stratagem.StrikeImpactVfxPreset;
import javax.annotation.Nullable;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.Event;

/** Fired once on the game bus, on the server thread, before custom strike damage or terrain edits. */
public final class StrikeDestructionEvent extends Event {
    private final ServerLevel level;
    private final Vec3 center;
    private final StrikeImpactVfxPreset preset;
    private final double craterRadius;
    private final double outerRadius;
    @Nullable private final Entity owner;

    public StrikeDestructionEvent(ServerLevel level, Vec3 center, StrikeImpactVfxPreset preset,
            double craterRadius, double outerRadius, @Nullable Entity owner) {
        this.level = level;
        this.center = center;
        this.preset = preset;
        this.craterRadius = craterRadius;
        this.outerRadius = outerRadius;
        this.owner = owner;
    }

    public ServerLevel level() { return level; }
    public Vec3 center() { return center; }
    public StrikeImpactVfxPreset preset() { return preset; }
    public double craterRadius() { return craterRadius; }
    public double outerRadius() { return outerRadius; }
    @Nullable public Entity owner() { return owner; }
}
