package com.aeroseira.cbcstratagems.stratagem;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.Comparator;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

public record StratagemTargetingSpec(
        StratagemTargetingType type,
        StratagemTargetMode mode,
        StratagemTargetDistribution distribution,
        double radius,
        double startOffsetX,
        double startOffsetZ,
        double endOffsetX,
        double endOffsetZ,
        double lockRadius,
        boolean hostileOnly,
        boolean relativeToThrower,
        double pathSpeed
) {
    public static final StratagemTargetingSpec DEFAULT = new StratagemTargetingSpec(
            StratagemTargetingType.PRECISE,
            StratagemTargetMode.MARKER,
            StratagemTargetDistribution.POINT,
            0.0D,
            0.0D,
            0.0D,
            0.0D,
            0.0D,
            32.0D,
            true,
            false,
            0.0D
    );

    public static final Codec<StratagemTargetingSpec> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            StratagemTargetingType.CODEC.optionalFieldOf("type", DEFAULT.type()).forGetter(StratagemTargetingSpec::type),
            StratagemTargetMode.CODEC.optionalFieldOf("mode", DEFAULT.mode()).forGetter(StratagemTargetingSpec::mode),
            StratagemTargetDistribution.CODEC.optionalFieldOf("distribution", DEFAULT.distribution()).forGetter(StratagemTargetingSpec::distribution),
            Codec.DOUBLE.optionalFieldOf("radius", DEFAULT.radius()).forGetter(StratagemTargetingSpec::radius),
            Codec.DOUBLE.optionalFieldOf("start_offset_x", DEFAULT.startOffsetX()).forGetter(StratagemTargetingSpec::startOffsetX),
            Codec.DOUBLE.optionalFieldOf("start_offset_z", DEFAULT.startOffsetZ()).forGetter(StratagemTargetingSpec::startOffsetZ),
            Codec.DOUBLE.optionalFieldOf("end_offset_x", DEFAULT.endOffsetX()).forGetter(StratagemTargetingSpec::endOffsetX),
            Codec.DOUBLE.optionalFieldOf("end_offset_z", DEFAULT.endOffsetZ()).forGetter(StratagemTargetingSpec::endOffsetZ),
            Codec.DOUBLE.optionalFieldOf("lock_radius", DEFAULT.lockRadius()).forGetter(StratagemTargetingSpec::lockRadius),
            Codec.BOOL.optionalFieldOf("hostile_only", DEFAULT.hostileOnly()).forGetter(StratagemTargetingSpec::hostileOnly),
            Codec.BOOL.optionalFieldOf("relative_to_thrower", false).forGetter(StratagemTargetingSpec::relativeToThrower),
            Codec.DOUBLE.optionalFieldOf("path_speed", 0.0D).forGetter(StratagemTargetingSpec::pathSpeed)
    ).apply(instance, StratagemTargetingSpec::new));

    public static final StreamCodec<RegistryFriendlyByteBuf, StratagemTargetingSpec> STREAM_CODEC = new StreamCodec<>() {
        @Override
        public StratagemTargetingSpec decode(RegistryFriendlyByteBuf buffer) {
            return new StratagemTargetingSpec(
                    StratagemTargetingType.STREAM_CODEC.decode(buffer),
                    StratagemTargetMode.STREAM_CODEC.decode(buffer),
                    StratagemTargetDistribution.STREAM_CODEC.decode(buffer),
                    ByteBufCodecs.DOUBLE.decode(buffer),
                    ByteBufCodecs.DOUBLE.decode(buffer),
                    ByteBufCodecs.DOUBLE.decode(buffer),
                    ByteBufCodecs.DOUBLE.decode(buffer),
                    ByteBufCodecs.DOUBLE.decode(buffer),
                    ByteBufCodecs.DOUBLE.decode(buffer),
                    ByteBufCodecs.BOOL.decode(buffer),
                    ByteBufCodecs.BOOL.decode(buffer),
                    ByteBufCodecs.DOUBLE.decode(buffer)
            );
        }

        @Override
        public void encode(RegistryFriendlyByteBuf buffer, StratagemTargetingSpec value) {
            StratagemTargetingType.STREAM_CODEC.encode(buffer, value.type());
            StratagemTargetMode.STREAM_CODEC.encode(buffer, value.mode());
            StratagemTargetDistribution.STREAM_CODEC.encode(buffer, value.distribution());
            ByteBufCodecs.DOUBLE.encode(buffer, value.radius());
            ByteBufCodecs.DOUBLE.encode(buffer, value.startOffsetX());
            ByteBufCodecs.DOUBLE.encode(buffer, value.startOffsetZ());
            ByteBufCodecs.DOUBLE.encode(buffer, value.endOffsetX());
            ByteBufCodecs.DOUBLE.encode(buffer, value.endOffsetZ());
            ByteBufCodecs.DOUBLE.encode(buffer, value.lockRadius());
            ByteBufCodecs.BOOL.encode(buffer, value.hostileOnly());
            ByteBufCodecs.BOOL.encode(buffer, value.relativeToThrower());
            ByteBufCodecs.DOUBLE.encode(buffer, value.pathSpeed());
        }
    };

    public StratagemTargetingSpec {
        if (type == StratagemTargetingType.PRECISE && distribution == StratagemTargetDistribution.RANDOM_DISC) {
            type = StratagemTargetingType.RANDOM_AREA;
        }
    }

    public static StratagemTargetingSpec legacy(double targetScatter) {
        return new StratagemTargetingSpec(
                targetScatter > 0.0D ? StratagemTargetingType.RANDOM_AREA : StratagemTargetingType.PRECISE,
                StratagemTargetMode.MARKER,
                targetScatter > 0.0D ? StratagemTargetDistribution.RANDOM_DISC : StratagemTargetDistribution.POINT,
                targetScatter,
                0.0D,
                0.0D,
                0.0D,
                0.0D,
                DEFAULT.lockRadius(),
                DEFAULT.hostileOnly(),
                false,
                0.0D
        );
    }

    public StratagemTargetingSpec normalized() {
        return new StratagemTargetingSpec(
                type,
                mode,
                distribution,
                radius,
                startOffsetX,
                startOffsetZ,
                endOffsetX,
                endOffsetZ,
                lockRadius,
                hostileOnly,
                relativeToThrower,
                pathSpeed
        );
    }

    public StratagemTargetingSpec withPathSpeed(double speed) {
        return new StratagemTargetingSpec(type, mode, distribution, radius, startOffsetX, startOffsetZ,
                endOffsetX, endOffsetZ, lockRadius, hostileOnly, relativeToThrower, speed);
    }

    public Vec3 targetPosition(ServerLevel level, Vec3 markerPosition, int shotIndex, int shotCount, Entity owner, float throwerYaw) {
        return targetPosition(level, markerPosition, shotIndex, shotCount, 0, owner, throwerYaw);
    }

    public Vec3 targetPosition(ServerLevel level, Vec3 markerPosition, StratagemFireSchedule.ScheduledShot shot,
                               Entity owner, float throwerYaw) {
        return targetPosition(level, markerPosition, shot.shotIndex(), shot.shotCount(), shot.elapsedVolleyTicks(), owner, throwerYaw);
    }

    private Vec3 targetPosition(ServerLevel level, Vec3 markerPosition, int shotIndex, int shotCount,
                               double elapsedVolleyTicks, Entity owner, float throwerYaw) {
        return switch (type) {
            case PRECISE -> markerPosition;
            case RANDOM_AREA -> markerPosition.add(worldOffset(randomDiscOffset(level, radius), throwerYaw));
            case VECTOR_PATH -> markerPosition.add(worldOffset(vectorPathOffset(shotIndex, shotCount, elapsedVolleyTicks), throwerYaw));
            case AUTO_LOCK -> {
                var target = lockTarget(level, markerPosition, owner == null ? null : owner.getUUID(), null);
                yield target == null ? markerPosition : target.getBoundingBox().getCenter();
            }
        };
    }

    private Vec3 worldOffset(Vec3 offset, float throwerYaw) {
        return relativeToThrower ? StratagemOrientation.toWorld(offset, throwerYaw) : offset;
    }

    @Deprecated
    public Vec3 offset(ServerLevel level) {
        return randomDiscOffset(level, radius);
    }

    private Vec3 randomDiscOffset(ServerLevel level, double radius) {
        if (radius <= 0.0D) {
            return Vec3.ZERO;
        }

        double angle = level.random.nextDouble() * Math.PI * 2.0D;
        double distance = Math.sqrt(level.random.nextDouble()) * radius;
        return new Vec3(Math.cos(angle) * distance, 0.0D, Math.sin(angle) * distance);
    }

    /** Offset in the target plane, before optional rotation into world coordinates. */
    public Vec3 vectorPathOffset(int shotIndex, int shotCount, double elapsedVolleyTicks) {
        double dx = endOffsetX - startOffsetX;
        double dz = endOffsetZ - startOffsetZ;
        double progress;
        if (pathSpeed > 0.0D) {
            double length = Math.hypot(dx, dz);
            progress = length <= 1e-6D ? 0.0D : Math.min(1.0D, pathSpeed * (elapsedVolleyTicks / 20.0D) / length);
        } else {
            progress = shotCount <= 1 ? 0.0D : (double) shotIndex / (shotCount - 1);
        }
        return new Vec3(startOffsetX + dx * progress, 0.0D, startOffsetZ + dz * progress);
    }

    @Nullable
    public LivingEntity lockTarget(ServerLevel level, Vec3 marker, @Nullable UUID owner, @Nullable LivingEntity current) {
        var area = new AABB(marker, marker).inflate(lockRadius);
        var priority = Comparator.comparingDouble(LivingEntity::getMaxHealth).reversed()
                .thenComparingDouble(e -> e.distanceToSqr(marker)).thenComparingInt(Entity::getId);
        var best = level.getEntitiesOfClass(LivingEntity.class, area, e -> validTarget(e, owner)
                && e.distanceToSqr(marker) <= lockRadius * lockRadius).stream().min(priority).orElse(null);
        double retention = lockRadius * 1.25;
        if (current != null && validTarget(current, owner) && current.distanceToSqr(marker) <= retention * retention
                && (best == null || current.getMaxHealth() >= best.getMaxHealth())) return current;
        return best;
    }

    private boolean validTarget(LivingEntity entity, @Nullable UUID owner) {
        return entity.isAlive() && !entity.isSpectator() && !entity.isInvulnerable()
                && !entity.getUUID().equals(owner) && (!hostileOnly || entity instanceof Enemy);
    }
}
