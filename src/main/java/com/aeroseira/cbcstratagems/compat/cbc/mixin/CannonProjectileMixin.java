package com.aeroseira.cbcstratagems.compat.cbc.mixin;

import com.aeroseira.cbcstratagems.stratagem.ProjectileAudio;
import com.aeroseira.cbcstratagems.compat.cbc.CbcBlockImpactPacket;
import com.aeroseira.cbcstratagems.compat.cbc.CbcLaunchModifiers;
import com.aeroseira.cbcstratagems.compat.cbc.CbcStrikeShells;
import com.aeroseira.cbcstratagems.stratagem.StratagemImpactEffect;
import com.aeroseira.cbcstratagems.stratagem.StratagemLaunchSpec;
import com.aeroseira.cbcstratagems.stratagem.StratagemMotionMode;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import org.joml.Vector3f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import rbasamoyai.createbigcannons.munitions.AbstractCannonProjectile;
import rbasamoyai.createbigcannons.munitions.config.components.BallisticPropertiesComponent;
import rbasamoyai.createbigcannons.network.CBCNeoForgePacket;
import rbasamoyai.createbigcannons.network.ClientboundPlayBlockHitEffectPacket;
import rbasamoyai.createbigcannons.network.RootPacket;

@Mixin(value = AbstractCannonProjectile.class, remap = false)
abstract class CannonProjectileMixin extends Projectile implements CbcLaunchModifiers {
    @Unique private static final EntityDataAccessor<Byte> cbcStratagems$flags =
            SynchedEntityData.defineId(AbstractCannonProjectile.class, EntityDataSerializers.BYTE);
    // One synchronized tuple, replaced as a unit. NaN leaves that ammo property untouched.
    @Unique private static final EntityDataAccessor<Vector3f> cbcStratagems$overrides =
            SynchedEntityData.defineId(AbstractCannonProjectile.class, EntityDataSerializers.VECTOR3);
    @Unique private static final String cbcStratagems$ballisticsTag = "cbc_stratagems:ballistics";
    @Shadow public abstract void setProjectileMass(float mass);
    @Shadow public abstract float getProjectileMass();
    @Shadow protected abstract Vec3 getForces(Vec3 position, Vec3 velocity);

    @Override
    public Vec3 cbcStratagems$forces(Vec3 position, Vec3 velocity) {
        return getForces(position, velocity);
    }

    @Unique private static final String cbcStratagems$tag = "cbc_stratagems:launch_flags";
    @Unique private static final int GLIDE = 1, HIDE_SMOKE = 2, NO_RICOCHET = 4, SPARKS = 8, NO_EFFECT = 16;

    protected CannonProjectileMixin(EntityType<? extends Projectile> type, Level level) {
        super(type, level);
    }

    @Override
    public boolean shouldRenderAtSqrDistance(double distance) {
        double range = CbcStrikeShells.PROJECTILE_RENDER_RANGE * Math.max(0.5D, getViewScale());
        return distance < range * range;
    }

    @Override
    public AABB getBoundingBoxForCulling() {
        Vec3 motion = getDeltaMovement();
        AABB bounds = super.getBoundingBoxForCulling().inflate(2.0D);
        // Include both ends of an interpolated tick, even when the model crosses the frustum edge.
        return motion.lengthSqr() > 1.0E-4D
                ? bounds.inflate(Math.abs(motion.x), Math.abs(motion.y), Math.abs(motion.z))
                : bounds;
    }

    @Inject(method = "defineSynchedData", at = @At("TAIL"))
    private void cbcStratagems$defineFlags(SynchedEntityData.Builder builder, CallbackInfo ci) {
        builder.define(cbcStratagems$flags, (byte) 0);
        builder.define(cbcStratagems$overrides, new Vector3f(Float.NaN));
    }

    @Override
    public void cbcStratagems$apply(StratagemLaunchSpec launch) {
        ProjectileAudio.configure(this, launch);
        int flags = switch (launch.impactEffect()) {
            case DEFAULT -> 0;
            case NONE -> NO_EFFECT;
            case SPARKS -> SPARKS;
        };
        if (launch.motionMode() == StratagemMotionMode.GLIDE) flags |= GLIDE;
        if (!launch.smokeTrail()) flags |= HIDE_SMOKE;
        if (launch.noRicochet()) flags |= NO_RICOCHET;
        getEntityData().set(cbcStratagems$flags, (byte) flags);
        getEntityData().set(cbcStratagems$overrides, new Vector3f(launch.durabilityMass().orElse(Float.NaN),
                launch.penetration().orElse(Float.NaN), launch.toughness().orElse(Float.NaN)));
        launch.durabilityMass().ifPresent(this::setProjectileMass);
    }

    @Override
    public boolean cbcStratagems$blocksPenetration() {
        return getEntityData().get(cbcStratagems$overrides).x == 0;
    }

    @Override
    public BallisticPropertiesComponent cbcStratagems$ballistics(BallisticPropertiesComponent ammo) {
        Vector3f overrides = getEntityData().get(cbcStratagems$overrides);
        if (Float.isNaN(overrides.x) && Float.isNaN(overrides.y) && Float.isNaN(overrides.z)) return ammo;
        return new BallisticPropertiesComponent(ammo.gravity(), ammo.drag(), ammo.isQuadraticDrag(),
                Float.isNaN(overrides.x) ? ammo.durabilityMass() : overrides.x,
                Float.isNaN(overrides.y) ? ammo.penetration() : overrides.y,
                Float.isNaN(overrides.z) ? ammo.toughness() : overrides.z, ammo.deflection());
    }

    // The getter is abstract. Intercept its virtual dispatch where CBC consumes overridden fields.
    @ModifyExpressionValue(method = "onHitEntity", at = @At(value = "INVOKE",
            target = "Lrbasamoyai/createbigcannons/munitions/AbstractCannonProjectile;getBallisticProperties()Lrbasamoyai/createbigcannons/munitions/config/components/BallisticPropertiesComponent;"))
    private BallisticPropertiesComponent cbcStratagems$entityBallistics(BallisticPropertiesComponent ammo) {
        return cbcStratagems$ballistics(ammo);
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
        Vector3f overrides = getEntityData().get(cbcStratagems$overrides);
        CompoundTag values = new CompoundTag();
        if (!Float.isNaN(overrides.x)) values.putFloat("durability_mass", overrides.x);
        if (!Float.isNaN(overrides.y)) values.putFloat("penetration", overrides.y);
        if (!Float.isNaN(overrides.z)) values.putFloat("toughness", overrides.z);
        if (!values.isEmpty()) tag.put(cbcStratagems$ballisticsTag, values);
    }

    @Inject(method = "readAdditionalSaveData", at = @At("TAIL"))
    private void cbcStratagems$loadFlags(CompoundTag tag, CallbackInfo ci) {
        getEntityData().set(cbcStratagems$flags, tag.getByte(cbcStratagems$tag));
        CompoundTag values = tag.getCompound(cbcStratagems$ballisticsTag);
        float mass = cbcStratagems$readOverride(values, "durability_mass");
        getEntityData().set(cbcStratagems$overrides, new Vector3f(mass,
                cbcStratagems$readOverride(values, "penetration"), cbcStratagems$readOverride(values, "toughness")));
        if (!Float.isNaN(mass)) {
            // CBC just restored the remaining mass. Reloading must not replenish a spent round.
            setProjectileMass(tag.contains("ProjectileMass", Tag.TAG_ANY_NUMERIC) ? Math.min(mass, getProjectileMass()) : mass);
        }
    }

    @Unique
    private static float cbcStratagems$readOverride(CompoundTag values, String key) {
        return values.contains(key, Tag.TAG_FLOAT) ? values.getFloat(key) : Float.NaN;
    }

    @Inject(method = "getForces", at = @At("HEAD"), cancellable = true)
    private void cbcStratagems$glide(Vec3 position, Vec3 velocity, CallbackInfoReturnable<Vec3> cir) {
        if (cbcStratagems$glides()) cir.setReturnValue(Vec3.ZERO);
    }

    @org.spongepowered.asm.mixin.injection.ModifyArg(method = "clipAndDamage", index = 2, at = @At(value = "INVOKE",
            target = "Lrbasamoyai/createbigcannons/munitions/AbstractCannonProjectile;calculateBlockPenetration(Lrbasamoyai/createbigcannons/munitions/ProjectileContext;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/phys/BlockHitResult;)Lrbasamoyai/createbigcannons/munitions/AbstractCannonProjectile$ImpactResult;"))
    private net.minecraft.world.phys.BlockHitResult cbcStratagems$contactBlock(net.minecraft.world.phys.BlockHitResult hit) {
        ProjectileAudio.contact(this, hit.getLocation());
        return hit;
    }

    @org.spongepowered.asm.mixin.injection.ModifyArg(method = "clipAndDamage", index = 0, at = @At(value = "INVOKE",
            target = "Lrbasamoyai/createbigcannons/munitions/AbstractCannonProjectile;onHitEntity(Lnet/minecraft/world/entity/Entity;Lrbasamoyai/createbigcannons/munitions/ProjectileContext;)Z"))
    private Entity cbcStratagems$contactEntity(Entity target) {
        ProjectileAudio.contact(this, target.getBoundingBox().getCenter());
        return target;
    }

    @WrapWithCondition(method = "clipAndDamage", at = @At(value = "INVOKE",
            target = "Lrbasamoyai/createbigcannons/multiloader/NetworkPlatform;sendToClientTracking(Lrbasamoyai/createbigcannons/network/RootPacket;Lnet/minecraft/world/entity/Entity;)V"))
    private boolean cbcStratagems$sendImpact(RootPacket packet, Entity tracked) {
        if (!(packet instanceof ClientboundPlayBlockHitEffectPacket hit)
                || hit.blockState().getBlock() instanceof LiquidBlock || !(tracked.level() instanceof ServerLevel level)) return true;
        // clipAndDamage sends before the entity moves. The hit can already be in another player's view.
        var chunk = new ChunkPos(BlockPos.containing(hit.x(), hit.y(), hit.z()));
        var effect = cbcStratagems$impactEffect();
        PacketDistributor.sendToPlayersTrackingChunk(level, chunk, effect == StratagemImpactEffect.DEFAULT
                ? new CBCNeoForgePacket(hit) : new CbcBlockImpactPacket(hit, effect));
        return false;
    }
}
