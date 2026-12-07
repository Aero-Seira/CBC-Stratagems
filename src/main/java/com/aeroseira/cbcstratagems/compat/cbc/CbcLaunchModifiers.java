package com.aeroseira.cbcstratagems.compat.cbc;

import com.aeroseira.cbcstratagems.stratagem.StratagemImpactEffect;
import com.aeroseira.cbcstratagems.stratagem.StratagemLaunchSpec;
import rbasamoyai.createbigcannons.munitions.config.components.BallisticPropertiesComponent;

/** Implemented by the CBC base projectile mixin. */
public interface CbcLaunchModifiers {
    net.minecraft.world.phys.Vec3 cbcStratagems$forces(net.minecraft.world.phys.Vec3 position, net.minecraft.world.phys.Vec3 velocity);
    void cbcStratagems$apply(StratagemLaunchSpec launch);
    BallisticPropertiesComponent cbcStratagems$ballistics(BallisticPropertiesComponent ammo);
    boolean cbcStratagems$blocksPenetration();
    boolean cbcStratagems$glides();
    boolean cbcStratagems$smokeTrail();
    boolean cbcStratagems$noRicochet();
    StratagemImpactEffect cbcStratagems$impactEffect();
}
