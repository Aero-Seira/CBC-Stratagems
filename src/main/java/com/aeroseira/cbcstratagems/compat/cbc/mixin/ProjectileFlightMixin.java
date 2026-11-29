package com.aeroseira.cbcstratagems.compat.cbc.mixin;

import com.aeroseira.cbcstratagems.compat.cbc.CbcLaunchModifiers;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Slice;
import rbasamoyai.createbigcannons.munitions.autocannon.AbstractAutocannonProjectile;
import rbasamoyai.createbigcannons.munitions.big_cannon.AbstractBigCannonProjectile;

@Mixin(value = {AbstractBigCannonProjectile.class, AbstractAutocannonProjectile.class}, remap = false)
abstract class ProjectileFlightMixin implements CbcLaunchModifiers {
    @WrapWithCondition(method = "tick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;addAlwaysVisibleParticle(Lnet/minecraft/core/particles/ParticleOptions;ZDDDDDD)V"))
    private boolean cbcStratagems$emitTrail(Level level, ParticleOptions particle, boolean force,
                                            double x, double y, double z, double dx, double dy, double dz) {
        return cbcStratagems$smokeTrail();
    }

    @ModifyExpressionValue(method = "calculateBlockPenetration", at = @At(value = "INVOKE",
            target = "Ljava/lang/Boolean;booleanValue()Z", ordinal = 0), slice = @Slice(from = @At(value = "FIELD",
            target = "Lrbasamoyai/createbigcannons/config/CBCCfgMunitions;projectilesCanBounce:Lnet/createmod/catnip/config/ConfigBase$ConfigBool;")))
    private boolean cbcStratagems$allowBlockBounce(boolean allowed) {
        return allowed && !cbcStratagems$noRicochet();
    }
}
