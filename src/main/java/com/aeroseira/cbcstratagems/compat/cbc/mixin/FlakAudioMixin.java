package com.aeroseira.cbcstratagems.compat.cbc.mixin;

import com.aeroseira.cbcstratagems.compat.cbc.CbcProjectileAudio;
import net.minecraft.core.Position;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import rbasamoyai.createbigcannons.munitions.autocannon.flak.FlakAutocannonProjectile;

@Mixin(value = FlakAutocannonProjectile.class, remap = false)
abstract class FlakAudioMixin {
    @Inject(method = "detonate", at = @At("HEAD"))
    private void cbcStratagems$blast(Position pos, CallbackInfo ci) {
        CbcProjectileAudio.detonate((Entity)(Object)this, pos);
    }
}
