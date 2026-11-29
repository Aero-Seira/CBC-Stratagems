package com.aeroseira.cbcstratagems.stratagem;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

/**
 * 统一时间线模型中的一个齐射（volley）：时间轴上的起点 + 爆发/重复参数。
 * 第 r 轮第 i 发的开火时刻为 start + r*repeatInterval + i*shotInterval。
 */
public record StratagemFireEntry(
        StratagemProjectileStackSpec projectileStack,
        int startTicks,
        int shots,
        double shotIntervalTicks,
        int repeat,
        int repeatIntervalTicks,
        StratagemTargetingSpec targeting,
        StratagemTrajectorySpec trajectory,
        StratagemLaunchSpec launch
) {
    public static final Codec<StratagemFireEntry> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            StratagemProjectileStackSpec.CODEC.fieldOf("projectile_stack").forGetter(StratagemFireEntry::projectileStack),
            Codec.INT.optionalFieldOf("start_ticks", 0).forGetter(StratagemFireEntry::startTicks),
            Codec.INT.optionalFieldOf("shots", 1).forGetter(StratagemFireEntry::shots),
            Codec.DOUBLE.optionalFieldOf("shot_interval_ticks", 0.0D).forGetter(StratagemFireEntry::shotIntervalTicks),
            Codec.INT.optionalFieldOf("repeat", 1).forGetter(StratagemFireEntry::repeat),
            Codec.INT.optionalFieldOf("repeat_interval_ticks", 0).forGetter(StratagemFireEntry::repeatIntervalTicks),
            StratagemTargetingSpec.CODEC.optionalFieldOf("targeting", StratagemTargetingSpec.DEFAULT).forGetter(StratagemFireEntry::targeting),
            StratagemTrajectorySpec.CODEC.optionalFieldOf("trajectory", StratagemTrajectorySpec.DEFAULT).forGetter(StratagemFireEntry::trajectory),
            StratagemLaunchSpec.CODEC.optionalFieldOf("launch", StratagemLaunchSpec.DEFAULT).forGetter(StratagemFireEntry::launch)
    ).apply(instance, StratagemFireEntry::new));

    public static final StreamCodec<RegistryFriendlyByteBuf, StratagemFireEntry> STREAM_CODEC = new StreamCodec<>() {
        @Override
        public StratagemFireEntry decode(RegistryFriendlyByteBuf buffer) {
            return new StratagemFireEntry(
                    StratagemProjectileStackSpec.STREAM_CODEC.decode(buffer),
                    ByteBufCodecs.VAR_INT.decode(buffer),
                    ByteBufCodecs.VAR_INT.decode(buffer),
                    ByteBufCodecs.DOUBLE.decode(buffer),
                    ByteBufCodecs.VAR_INT.decode(buffer),
                    ByteBufCodecs.VAR_INT.decode(buffer),
                    StratagemTargetingSpec.STREAM_CODEC.decode(buffer),
                    StratagemTrajectorySpec.STREAM_CODEC.decode(buffer),
                    StratagemLaunchSpec.STREAM_CODEC.decode(buffer)
            );
        }

        @Override
        public void encode(RegistryFriendlyByteBuf buffer, StratagemFireEntry value) {
            StratagemProjectileStackSpec.STREAM_CODEC.encode(buffer, value.projectileStack());
            ByteBufCodecs.VAR_INT.encode(buffer, value.startTicks());
            ByteBufCodecs.VAR_INT.encode(buffer, value.shots());
            ByteBufCodecs.DOUBLE.encode(buffer, value.shotIntervalTicks());
            ByteBufCodecs.VAR_INT.encode(buffer, value.repeat());
            ByteBufCodecs.VAR_INT.encode(buffer, value.repeatIntervalTicks());
            StratagemTargetingSpec.STREAM_CODEC.encode(buffer, value.targeting());
            StratagemTrajectorySpec.STREAM_CODEC.encode(buffer, value.trajectory());
            StratagemLaunchSpec.STREAM_CODEC.encode(buffer, value.launch());
        }
    };

    public static StratagemFireEntry legacy(StratagemArtilleryEntry entry, int startTicks) {
        return new StratagemFireEntry(
                StratagemProjectileStackSpec.legacy(entry.projectile()),
                startTicks,
                entry.count(),
                entry.intervalTicks(),
                1,
                0,
                StratagemTargetingSpec.legacy(entry.targetScatter()),
                StratagemTrajectorySpec.legacy(entry),
                StratagemLaunchSpec.legacy(entry)
        );
    }

    public StratagemFireEntry normalized() {
        return new StratagemFireEntry(
                projectileStack.normalized(),
                startTicks,
                shots,
                shotIntervalTicks,
                repeat,
                repeatIntervalTicks,
                targeting.normalized(),
                trajectory.normalized(),
                launch.normalized()
        );
    }

    public StratagemFireEntry withTiming(int newStartTicks, int newShots, double newShotIntervalTicks, int newRepeat, int newRepeatIntervalTicks) {
        return new StratagemFireEntry(
                projectileStack,
                newStartTicks,
                newShots,
                newShotIntervalTicks,
                newRepeat,
                newRepeatIntervalTicks,
                targeting,
                trajectory,
                launch
        );
    }
}
