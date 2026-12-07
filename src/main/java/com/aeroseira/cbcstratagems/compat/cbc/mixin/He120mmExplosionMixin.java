package com.aeroseira.cbcstratagems.compat.cbc.mixin;

import com.aeroseira.cbcstratagems.compat.cbc.He120mmExplosionPacket;
import com.aeroseira.cbcstratagems.compat.cbc.He120mmShellProjectile;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import rbasamoyai.createbigcannons.munitions.ShellExplosion;
import rbasamoyai.createbigcannons.network.ClientboundCBCExplodePacket;
import rbasamoyai.createbigcannons.network.RootPacket;

@Mixin(value = ShellExplosion.class, remap = false)
abstract class He120mmExplosionMixin {
    @WrapWithCondition(method = "sendExplosionToClient", at = @At(value = "INVOKE",
            target = "Lrbasamoyai/createbigcannons/multiloader/NetworkPlatform;sendToClientPlayer(Lrbasamoyai/createbigcannons/network/RootPacket;Lnet/minecraft/server/level/ServerPlayer;)V"))
    private boolean cbcStratagems$routeHeEffects(RootPacket packet, ServerPlayer player) {
        var blast = (ShellExplosion)(Object)this;
        if (!(blast.getDirectSourceEntity() instanceof He120mmShellProjectile)) return true;
        PacketDistributor.sendToPlayer(player, new He120mmExplosionPacket((ClientboundCBCExplodePacket) packet));
        return false;
    }

    // CBC checks distance < volume * 16 before submitting any sound, independently of shake.
    @ModifyArg(method = "spawnParticles", index = 3, at = @At(value = "INVOKE",
            target = "Lrbasamoyai/createbigcannons/effects/particles/explosions/ShellBlastWaveEffectParticleData;<init>(DLnet/minecraft/core/Holder;Lnet/minecraft/sounds/SoundSource;FFFF)V"))
    private float cbcStratagems$waveVolume(float volume) {
        return (Object)this instanceof He120mmExplosionPacket.Effects ? 0 : volume;
    }
}
