package com.aeroseira.cbcstratagems.compat.cbc;

import com.aeroseira.cbcstratagems.destruction.StrafeBlast;
import com.aeroseira.cbcstratagems.stratagem.StratagemImpactEffect;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import rbasamoyai.createbigcannons.index.CBCMunitionPropertiesHandlers;
import rbasamoyai.createbigcannons.munitions.ProjectileContext;
import rbasamoyai.createbigcannons.munitions.autocannon.AbstractAutocannonProjectile;
import rbasamoyai.createbigcannons.munitions.config.components.BallisticPropertiesComponent;
import rbasamoyai.createbigcannons.munitions.config.components.EntityDamagePropertiesComponent;
import rbasamoyai.createbigcannons.munitions.fuzes.FuzeItem;

final class StrafeAutocannonProjectile extends AbstractAutocannonProjectile {
    private ItemStack fuze = ItemStack.EMPTY;
    private boolean spent;

    StrafeAutocannonProjectile(EntityType<? extends StrafeAutocannonProjectile> type, Level level) {
        super(type, level);
    }

    void setFuze(ItemStack fuze) {
        this.fuze = fuze;
    }

    private boolean canDetonate(Predicate<FuzeItem> check) {
        return !spent && !isRemoved() && !level().isClientSide && level().hasChunkAt(blockPosition())
                && fuze.getItem() instanceof FuzeItem item && check.test(item);
    }

    private void detonate(Vec3 center) {
        if (spent || !(level() instanceof ServerLevel server)) return;
        spent = true;
        removeNextTick = true;
        StrafeBlast.detonate(server, center, this, getOwner());
    }

    @Override
    public void tick() {
        super.tick();
        if (canDetonate(item -> item.onProjectileTick(fuze, this))) detonate(position());
    }

    @Override
    protected void expireProjectile() {
        if (canDetonate(item -> item.onProjectileExpiry(fuze, this))) detonate(position());
        super.expireProjectile();
    }

    @Override
    protected boolean onClip(ProjectileContext context, Vec3 from, Vec3 to) {
        if (super.onClip(context, from, to)) return true;
        if (!canDetonate(item -> item.onProjectileClip(fuze, this, from, to, context, false))) return false;
        detonate(context.getDetonationPositionForClip());
        return true;
    }

    @Override
    protected ImpactResult calculateBlockPenetration(ProjectileContext context, BlockState state, BlockHitResult hit) {
        var effect = ((CbcLaunchModifiers)(Object)this).cbcStratagems$impactEffect();
        var motion = getDeltaMovement();
        CbcStoppedBlockHit.apply(this, context, state, hit, motion.add(getForces(position(), motion)).reverse(),
                effect == StratagemImpactEffect.SPARKS);
        var stop = new ImpactResult(ImpactResult.KinematicOutcome.STOP, false);
        return new ImpactResult(stop.kinematics(), onImpact(hit, stop, context));
    }

    @Override
    public boolean mayInteract(Level world, BlockPos pos) {
        return false;
    }

    @Override
    protected boolean onHitEntity(Entity target, ProjectileContext context) {
        if (spent) return true;
        // CBC applies the direct hit, then dispatches onImpact. Zero-mass editor rounds still make contact.
        if (getProjectileMass() > 0) return super.onHitEntity(target, context);
        return onImpact(new EntityHitResult(target), new ImpactResult(ImpactResult.KinematicOutcome.STOP, false), context);
    }

    @Override
    protected boolean onImpact(HitResult hit, ImpactResult result, ProjectileContext context) {
        if (hit instanceof EntityHitResult entityHit) {
            var box = entityHit.getEntity().getBoundingBox();
            var start = position();
            var end = start.add(getDeltaMovement());
            var at = box.contains(start) ? start : box.clip(start, end).orElse(box.getCenter());
            return contact(new EntityHitResult(entityHit.getEntity(), at), result, context);
        }
        return contact(hit, result, context);
    }

    private boolean contact(HitResult hit, ImpactResult result, ProjectileContext context) {
        super.onImpact(hit, result, context);
        if (level().isClientSide) return false;
        if (!fuze.isEmpty() && !canDetonate(item -> item.onProjectileImpact(fuze, this, hit, result, false))) return false;
        detonate(hit.getLocation());
        return true;
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.put("Fuze", fuze.saveOptional(registryAccess()));
        tag.putBoolean("Spent", spent);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        setFuze(ItemStack.parseOptional(registryAccess(), tag.getCompound("Fuze")));
        spent = tag.getBoolean("Spent");
        if (spent) removeNextTick = true;
    }

    @Override
    public EntityDamagePropertiesComponent getDamageProperties() {
        return CBCMunitionPropertiesHandlers.INERT_AUTOCANNON_PROJECTILE.getPropertiesOf(this).damage();
    }

    @Override
    protected BallisticPropertiesComponent getBallisticProperties() {
        return CBCMunitionPropertiesHandlers.INERT_AUTOCANNON_PROJECTILE.getPropertiesOf(this).ballistics();
    }
}
