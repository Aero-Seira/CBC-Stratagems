package com.aeroseira.cbcstratagems.compat.cbc;

import com.aeroseira.cbcstratagems.stratagem.ProjectileAudio;
import com.aeroseira.cbcstratagems.stratagem.WorldSoundCurve;
import net.minecraft.core.Position;
import net.minecraft.world.entity.Entity;

public final class CbcProjectileAudio {
    private CbcProjectileAudio() {}

    public static void detonate(Entity projectile, Position pos) {
        if (!(projectile instanceof StrikeShellProjectile) && !(projectile instanceof He120mmShellProjectile))
            ProjectileAudio.explosion(projectile).ifPresent(id -> ProjectileAudio.play(projectile, pos, id, WorldSoundCurve.HEAVY));
    }
}
