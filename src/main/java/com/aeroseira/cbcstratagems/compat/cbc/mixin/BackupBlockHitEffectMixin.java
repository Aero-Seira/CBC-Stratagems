package com.aeroseira.cbcstratagems.compat.cbc.mixin;

import com.aeroseira.cbcstratagems.compat.cbc.CbcBlockImpactClient;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import rbasamoyai.createbigcannons.block_hit_effects.BackupBlockHitEffects;

@Mixin(value = BackupBlockHitEffects.class, remap = false)
abstract class BackupBlockHitEffectMixin {
    @WrapWithCondition(method = "backupSolidEffect", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;addParticle(Lnet/minecraft/core/particles/ParticleOptions;ZDDDDDD)V"))
    private static boolean cbcStratagems$particles(Level level, ParticleOptions particle, boolean force,
                                                   double x, double y, double z, double dx, double dy, double dz) {
        return CbcBlockImpactClient.emitFallback(level, particle, force, x, y, z, dx, dy, dz);
    }
}
