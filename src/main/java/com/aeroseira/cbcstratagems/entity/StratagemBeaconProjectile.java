package com.aeroseira.cbcstratagems.entity;

import com.aeroseira.cbcstratagems.network.ClientboundStratagemUiSoundPacket;
import com.aeroseira.cbcstratagems.registry.ModEntityTypes;
import com.aeroseira.cbcstratagems.registry.ModItems;
import com.aeroseira.cbcstratagems.registry.ModSoundEvents;
import com.aeroseira.cbcstratagems.stratagem.StratagemRegistry;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.ThrowableItemProjectile;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;

public class StratagemBeaconProjectile extends ThrowableItemProjectile {
    private static final String STRATAGEM_ID_KEY = "stratagem_id";

    static final String THROWER_YAW_KEY = "thrower_yaw";

    private ResourceLocation stratagemId;
    private float throwerYaw;
    private long firstBounce = -1;
    private final Quaternionf previousRoll = new Quaternionf(), roll = new Quaternionf();

    public Quaternionf rotation(float partial) { return new Quaternionf(previousRoll).slerp(roll, partial); }

    public StratagemBeaconProjectile(EntityType<? extends StratagemBeaconProjectile> entityType, Level level) {
        super(entityType, level);
    }

    public StratagemBeaconProjectile(Level level, LivingEntity shooter) {
        super(ModEntityTypes.STRATAGEM_BEACON.get(), shooter, level);
        this.throwerYaw = shooter.getYRot();
    }

    public StratagemBeaconProjectile(Level level, LivingEntity shooter, ResourceLocation stratagemId) {
        this(level, shooter);
        this.stratagemId = stratagemId;
    }

    @Override
    public boolean shouldRenderAtSqrDistance(double distance) {
        double range = 256.0D * Math.max(0.5D, getViewScale());
        return distance < range * range;
    }

    @Override
    protected Item getDefaultItem() {
        return ModItems.STRATAGEM_DEVICE.get();
    }

    @Override
    public void addAdditionalSaveData(CompoundTag compound) {
        super.addAdditionalSaveData(compound);
        compound.putLong("first_bounce", firstBounce);
        compound.putFloat(THROWER_YAW_KEY, throwerYaw);
        if (stratagemId != null) {
            compound.putString(STRATAGEM_ID_KEY, stratagemId.toString());
        }
    }

    @Override
    public void readAdditionalSaveData(CompoundTag compound) {
        super.readAdditionalSaveData(compound);
        firstBounce = compound.contains("first_bounce") ? compound.getLong("first_bounce") : -1;
        throwerYaw = compound.getFloat(THROWER_YAW_KEY);
        ResourceLocation.read(compound.getString(STRATAGEM_ID_KEY)).result().ifPresent(id -> stratagemId = id);
    }

    @Override
    public void tick() {
        baseTick();
        if (tickCount == 1) gameEvent(net.minecraft.world.level.gameevent.GameEvent.PROJECTILE_SHOOT, getOwner());
        if (!level().isClientSide && firstBounce >= 0 && level().getGameTime() - firstBounce >= 80) {
            discard();
            return;
        }
        previousRoll.set(roll);
        double remaining = 1;
        for (int i = 0; i < 4 && remaining > .0001; i++) {
            Vec3 start = position(), velocity = getDeltaMovement();
            Vec3 end = start.add(velocity.scale(remaining));
            var hit = level().clip(new ClipContext(start, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, this));
            boolean contact = hit.getType() == HitResult.Type.BLOCK
                    && !net.neoforged.neoforge.event.EventHooks.onProjectileImpact(this, hit);
            Vec3 next = contact ? hit.getLocation() : end;
            Vec3 travel = next.subtract(start);
            setPos(next);
            if (level().isClientSide && travel.horizontalDistance() > .00001) {
                var axis = new Vec3(travel.z, 0, -travel.x).normalize();
                roll.premul(new Quaternionf().rotationAxis((float)(2 * travel.horizontalDistance() / getBbWidth()),
                        (float)axis.x, 0, (float)axis.z)).normalize();
            }
            if (!contact) break;
            onHit(hit);
            if (hit.getDirection() == Direction.UP || isRemoved()) return;
            remaining -= travel.length() / Math.max(.00001, velocity.length());
            hasImpulse = true;
        }
        checkInsideBlocks();
        updateRotation();
        setDeltaMovement(getDeltaMovement().scale(isInWater() ? .8 : .99));
        applyGravity();
    }

    @Override
    protected void onHitBlock(BlockHitResult hit) {
        // Targets score silently. Other projectile-hit callbacks can ring, chime or break blocks.
        // Projectile.onHit still emits the ordinary landing vibration after this callback.
        if (level().getBlockState(hit.getBlockPos()).is(net.minecraft.world.level.block.Blocks.TARGET)) {
            super.onHitBlock(hit);
        }
    }

    @Override
    protected void onHit(HitResult result) {
        super.onHit(result);
        if (!(result instanceof BlockHitResult hit)) return;
        var velocity = getDeltaMovement();
        if (hit.getDirection() == Direction.UP) {
            if (!level().isClientSide) { spawnMarker(hit); discard(); }
            setDeltaMovement(Vec3.ZERO);
            return;
        }
        if (firstBounce < 0) firstBounce = level().getGameTime();
        var normal = Vec3.atLowerCornerOf(hit.getDirection().getNormal());
        double incoming = velocity.dot(normal);
        setDeltaMovement(velocity.subtract(normal.scale(incoming)).scale(.88)
                .add(normal.scale(Math.min(.9, Math.abs(incoming) * .55))));
        setPos(hit.getLocation().add(normal.scale(.002)));
    }

    private void spawnMarker(BlockHitResult result) {
        if (!(this.level() instanceof ServerLevel serverLevel) || stratagemId == null || StratagemRegistry.get(stratagemId).isEmpty()) {
            return;
        }

        Entity owner = this.getOwner();
        if (!(owner instanceof ServerPlayer player)) {
            return;
        }

        StratagemMarkerEntity marker = new StratagemMarkerEntity(ModEntityTypes.STRATAGEM_MARKER.get(), serverLevel);
        marker.configure(stratagemId, player.getUUID(), result.getLocation(), throwerYaw);
        serverLevel.addFreshEntity(marker);
        ClientboundStratagemUiSoundPacket.send(player, ModSoundEvents.BEACON_LAND.getId(), 1F);
    }
}
