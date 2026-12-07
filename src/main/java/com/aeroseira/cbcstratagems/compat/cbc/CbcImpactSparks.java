// SPDX-License-Identifier: MIT
package com.aeroseira.cbcstratagems.compat.cbc;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.phys.Vec3;
import rbasamoyai.createbigcannons.effects.particles.impacts.SparkParticleData;

/** Client-side bridge to CBC's spark provider, physics and native render type. */
public final class CbcImpactSparks {
    private CbcImpactSparks() {}

    public static void spawn(ClientLevel level, Vec3 at, Vec3 velocity, float green, float blue) {
        var client = Minecraft.getInstance();
        if (client.level != level) return;
        var particle = client.particleEngine.createParticle(new SparkParticleData(1, green, blue),
                at.x, at.y, at.z, velocity.x, velocity.y, velocity.z);
        // CBC draws the last displacement. Prime its native tick before the engine drains new births.
        if (particle != null) particle.tick();
    }
}
