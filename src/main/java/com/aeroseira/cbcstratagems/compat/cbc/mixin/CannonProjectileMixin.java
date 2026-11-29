package com.aeroseira.cbcstratagems.compat.cbc.mixin;

import com.aeroseira.cbcstratagems.compat.cbc.CbcBlockImpactPacket;
import com.aeroseira.cbcstratagems.compat.cbc.CbcLaunchModifiers;
import com.aeroseira.cbcstratagems.stratagem.StratagemImpactEffect;
import com.aeroseira.cbcstratagems.stratagem.StratagemLaunchSpec;
import com.aeroseira.cbcstratagems.stratagem.StratagemMotionMode;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import rbasamoyai.createbigcannons.munitions.AbstractCannonProjectile;
import rbasamoyai.createbigcannons.network.ClientboundPlayBlockHitEffectPacket;
import rbasamoyai.createbigcannons.network.RootPacket;

@Mixin(value = AbstractCannonProjectile.class, remap = false)
abstract class CannonProjectileMixin extends Projectile implements CbcLaunchModifiers {
    @Unique private static final EntityDataAccessor<Byte> cbcStratagems$flags =
            SynchedEntityData.defineId(AbstractCannonProjectile.class, EntityDataSerializers.BYTE);
    @Unique private static final String cbcStratagems$tag = "cbc_stratagems:launch_flags";
    @Unique private static final int GLIDE = 1, HIDE_SMOKE = 2, NO_RICOCHET = 4, SPARKS = 8, NO_EFFECT = 16;

    protected CannonProjectileMixin(EntityType<? extends Projectile> type, Level level) {
        super(type, level);
    }

    @Inject(method = "defineSynchedData", at = @At("TAIL"))
    private void cbcStratagems$defineFlags(SynchedEntityData.Builder builder, CallbackInfo ci) {
        builder.define(cbcStratagems$flags, (byte) 0);
    }

    @Override
    public void cbcStratagems$apply(StratagemLaunchSpec launch) {
        int flags = switch (launch.impactEffect()) {
            case DEFAULT -> 0;
            case NONE -> NO_EFFECT;
            case SPARKS -> SPARKS;
        };
        if (launch.motionMode() == StratagemMotionMode.GLIDE) flags |= GLIDE;
        if (!launch.smokeTrail()) flags |= HIDE_SMOKE;
        if (launch.noRicochet()) flags |= NO_RICOCHET;
        getEntityData().set(cbcStratagems$flags, (byte) flags);
    }

    @Override
    public boolean cbcStratagems$glides() {
        return (getEntityData().get(cbcStratagems$flags) & GLIDE) != 0;
    }

    @Override
    public boolean cbcStratagems$smokeTrail() {
        return (getEntityData().get(cbcStratagems$flags) & HIDE_SMOKE) == 0;
    }

    @Override
    public boolean cbcStratagems$noRicochet() {
        return (getEntityData().get(cbcStratagems$flags) & NO_RICOCHET) != 0;
    }

    @Override
    public StratagemImpactEffect cbcStratagems$impactEffect() {
        byte flags = getEntityData().get(cbcStratagems$flags);
        if ((flags & SPARKS) != 0) return StratagemImpactEffect.SPARKS;
        return (flags & NO_EFFECT) != 0 ? StratagemImpactEffect.NONE : StratagemImpactEffect.DEFAULT;
    }

    @Inject(method = "addAdditionalSaveData", at = @At("TAIL"))
    private void cbcStratagems$saveFlags(CompoundTag tag, CallbackInfo ci) {
        byte flags = getEntityData().get(cbcStratagems$flags);
        if (flags != 0) tag.putByte(cbcStratagems$tag, flags);
    }

    @Inject(method = "readAdditionalSaveData", at = @At("TAIL"))
    private void cbcStratagems$loadFlags(CompoundTag tag, CallbackInfo ci) {
        getEntityData().set(cbcStratagems$flags, tag.getByte(cbcStratagems$tag));
    }

    @Inject(method = "getForces", at = @At("HEAD"), cancellable = true)
    private void cbcStratagems$glide(Vec3 position, Vec3 velocity, CallbackInfoReturnable<Vec3> cir) {
        if (cbcStratagems$glides()) cir.setReturnValue(Vec3.ZERO);
    }

    @WrapWithCondition(method = "clipAndDamage", at = @At(value = "INVOKE",
            target = "Lrbasamoyai/createbigcannons/multiloader/NetworkPlatform;sendToClientTracking(Lrbasamoyai/createbigcannons/network/RootPacket;Lnet/minecraft/world/entity/Entity;)V"))
    private boolean cbcStratagems$sendImpact(RootPacket packet, Entity tracked) {
        var effect = cbcStratagems$impactEffect();
        if (effect == StratagemImpactEffect.DEFAULT || !(packet instanceof ClientboundPlayBlockHitEffectPacket hit)
                || hit.blockState().getBlock() instanceof LiquidBlock) return true;
        PacketDistributor.sendToPlayersTrackingEntity(tracked, new CbcBlockImpactPacket(hit, effect));
        return false;
    }
}
