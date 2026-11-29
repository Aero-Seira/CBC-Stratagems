package com.aeroseira.cbcstratagems.compat.cbc.mixin;

import com.aeroseira.cbcstratagems.compat.cbc.CbcBlockImpactClient;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import rbasamoyai.createbigcannons.block_hit_effects.BlockHitEffect;
import rbasamoyai.createbigcannons.network.CBCClientHandlers;

@Mixin(value = CBCClientHandlers.class, remap = false)
abstract class BlockHitEffectMixin {
    @ModifyExpressionValue(method = "playBlockHitEffect", at = @At(value = "INVOKE",
            target = "Lrbasamoyai/createbigcannons/block_hit_effects/BlockHitEffectsHandler;getBlockProperties(Lnet/minecraft/world/level/block/state/BlockState;)Lrbasamoyai/createbigcannons/block_hit_effects/BlockHitEffect;"))
    private static BlockHitEffect cbcStratagems$particles(BlockHitEffect original) {
        return CbcBlockImpactClient.blockEffect(original);
    }
}
