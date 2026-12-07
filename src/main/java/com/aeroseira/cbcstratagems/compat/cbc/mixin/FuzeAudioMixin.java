package com.aeroseira.cbcstratagems.compat.cbc.mixin;

import com.aeroseira.cbcstratagems.compat.cbc.CbcProjectileAudio;
import com.aeroseira.cbcstratagems.stratagem.ProjectileAudio;
import net.minecraft.core.Position;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import rbasamoyai.createbigcannons.index.CBCDataComponents;
import rbasamoyai.createbigcannons.index.CBCItems;
import rbasamoyai.createbigcannons.munitions.big_cannon.FuzedBigCannonProjectile;

@Mixin(value = FuzedBigCannonProjectile.class, remap = false)
abstract class FuzeAudioMixin {
    @Shadow private ItemStack fuze;

    @Inject(method = "tick", at = @At("HEAD"))
    private void cbcStratagems$fuseTick(CallbackInfo ci) {
        if (fuze.is(CBCItems.DELAYED_IMPACT_FUZE.get()) && fuze.has(CBCDataComponents.ACTIVATED))
            ProjectileAudio.fuseTick((Entity)(Object)this);
    }

    @ModifyArg(method = {"tick", "onImpact", "onClip", "detonate()V"}, index = 0, at = @At(value = "INVOKE",
            target = "Lrbasamoyai/createbigcannons/munitions/big_cannon/FuzedBigCannonProjectile;detonate(Lnet/minecraft/core/Position;)V"))
    private Position cbcStratagems$blast(Position pos) {
        CbcProjectileAudio.detonate((Entity)(Object)this, pos);
        return pos;
    }
}
