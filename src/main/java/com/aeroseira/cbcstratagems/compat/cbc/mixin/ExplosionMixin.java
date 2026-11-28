package com.aeroseira.cbcstratagems.compat.cbc.mixin;

import com.aeroseira.cbcstratagems.compat.cbc.CbcExplosionCompat;
import net.minecraft.world.level.Explosion;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Explosion.class)
abstract class ExplosionMixin {
    @Inject(method = "explode", at = @At("HEAD"))
    private void cbcStratagems$beforeRaycast(CallbackInfo ci) {
        CbcExplosionCompat.beforeRaycast((Explosion) (Object) this);
    }
}
