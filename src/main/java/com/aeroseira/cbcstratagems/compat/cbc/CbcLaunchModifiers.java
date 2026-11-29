package com.aeroseira.cbcstratagems.compat.cbc;

import com.aeroseira.cbcstratagems.stratagem.StratagemImpactEffect;
import com.aeroseira.cbcstratagems.stratagem.StratagemLaunchSpec;

/** Implemented by the CBC base projectile mixin. */
public interface CbcLaunchModifiers {
    void cbcStratagems$apply(StratagemLaunchSpec launch);
    boolean cbcStratagems$glides();
    boolean cbcStratagems$smokeTrail();
    boolean cbcStratagems$noRicochet();
    StratagemImpactEffect cbcStratagems$impactEffect();
}
