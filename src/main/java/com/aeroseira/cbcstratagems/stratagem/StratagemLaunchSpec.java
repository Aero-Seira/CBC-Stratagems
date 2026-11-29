package com.aeroseira.cbcstratagems.stratagem;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;

public record StratagemLaunchSpec(
        int spawnHeight,
        double spawnScatter,
        float power,
        float spread,
        StratagemMotionMode motionMode,
        boolean smokeTrail,
        boolean noRicochet,
        StratagemImpactEffect impactEffect
) {
    public static final int DEFAULT_SPAWN_HEIGHT = 96;
    public static final double DEFAULT_SPAWN_SCATTER = 0.0D;
    public static final float DEFAULT_POWER = 8.0F;
    public static final float DEFAULT_SPREAD = 0.0F;

    public static final StratagemLaunchSpec DEFAULT = new StratagemLaunchSpec(
            DEFAULT_SPAWN_HEIGHT,
            DEFAULT_SPAWN_SCATTER,
            DEFAULT_POWER,
            DEFAULT_SPREAD
    );

    public StratagemLaunchSpec(int spawnHeight, double spawnScatter, float power, float spread) {
        this(spawnHeight, spawnScatter, power, spread, StratagemMotionMode.BALLISTIC, true, false, StratagemImpactEffect.DEFAULT);
    }

    public static final Codec<StratagemLaunchSpec> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Codec.INT.optionalFieldOf("spawn_height", DEFAULT.spawnHeight()).forGetter(StratagemLaunchSpec::spawnHeight),
            Codec.DOUBLE.optionalFieldOf("spawn_scatter", DEFAULT.spawnScatter()).forGetter(StratagemLaunchSpec::spawnScatter),
            Codec.FLOAT.optionalFieldOf("power", DEFAULT.power()).forGetter(StratagemLaunchSpec::power),
            Codec.FLOAT.optionalFieldOf("spread", DEFAULT.spread()).forGetter(StratagemLaunchSpec::spread),
            StratagemMotionMode.CODEC.optionalFieldOf("motion_mode", DEFAULT.motionMode()).forGetter(StratagemLaunchSpec::motionMode),
            Codec.BOOL.optionalFieldOf("smoke_trail", DEFAULT.smokeTrail()).forGetter(StratagemLaunchSpec::smokeTrail),
            Codec.BOOL.optionalFieldOf("no_ricochet", DEFAULT.noRicochet()).forGetter(StratagemLaunchSpec::noRicochet),
            StratagemImpactEffect.CODEC.optionalFieldOf("impact_effect", DEFAULT.impactEffect()).forGetter(StratagemLaunchSpec::impactEffect)
    ).apply(instance, StratagemLaunchSpec::new));

    public static final StreamCodec<RegistryFriendlyByteBuf, StratagemLaunchSpec> STREAM_CODEC = new StreamCodec<>() {
        @Override
        public StratagemLaunchSpec decode(RegistryFriendlyByteBuf buf) {
            return new StratagemLaunchSpec(buf.readVarInt(), buf.readDouble(), buf.readFloat(), buf.readFloat(),
                    buf.readEnum(StratagemMotionMode.class), buf.readBoolean(), buf.readBoolean(), buf.readEnum(StratagemImpactEffect.class));
        }

        @Override
        public void encode(RegistryFriendlyByteBuf buf, StratagemLaunchSpec value) {
            buf.writeVarInt(value.spawnHeight());
            buf.writeDouble(value.spawnScatter());
            buf.writeFloat(value.power());
            buf.writeFloat(value.spread());
            buf.writeEnum(value.motionMode());
            buf.writeBoolean(value.smokeTrail());
            buf.writeBoolean(value.noRicochet());
            buf.writeEnum(value.impactEffect());
        }
    };

    public static StratagemLaunchSpec legacy(StratagemArtilleryEntry entry) {
        return new StratagemLaunchSpec(entry.spawnHeight(), entry.spawnScatter(), entry.power(), entry.spread());
    }

    public StratagemLaunchSpec withLaunchParameters(int height, double scatter, float power, float spread) {
        return new StratagemLaunchSpec(height, scatter, power, spread, motionMode, smokeTrail, noRicochet, impactEffect);
    }

    public StratagemLaunchSpec withModifiers(StratagemMotionMode mode, boolean trail, boolean noBounce, StratagemImpactEffect effect) {
        return new StratagemLaunchSpec(spawnHeight, spawnScatter, power, spread, mode, trail, noBounce, effect);
    }

    public StratagemLaunchSpec normalized() {
        return this;
    }
}
