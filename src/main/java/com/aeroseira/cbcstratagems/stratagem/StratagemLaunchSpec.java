package com.aeroseira.cbcstratagems.stratagem;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.Optional;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;

public record StratagemLaunchSpec(
        int spawnHeight,
        double spawnScatter,
        float power,
        float spread,
        StratagemMotionMode motionMode,
        boolean smokeTrail,
        boolean noRicochet,
        StratagemImpactEffect impactEffect,
        Optional<Float> durabilityMass,
        Optional<Float> penetration,
        Optional<Float> toughness,
        StratagemOriginLock originLock,
        Optional<ResourceLocation> fireSound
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

    public StratagemLaunchSpec(int spawnHeight, double spawnScatter, float power, float spread, StratagemMotionMode motionMode,
                              boolean smokeTrail, boolean noRicochet, StratagemImpactEffect impactEffect) {
        this(spawnHeight, spawnScatter, power, spread, motionMode, smokeTrail, noRicochet, impactEffect,
                Optional.empty(), Optional.empty(), Optional.empty(), StratagemOriginLock.NONE, Optional.empty());
    }

    private static final Codec<ResourceLocation> SOUND_ID = Codec.STRING.comapFlatMap(StratagemLaunchSpec::parseFireSoundId, ResourceLocation::toString);

    public static DataResult<ResourceLocation> parseFireSoundId(String text) {
        ResourceLocation id = ResourceLocation.tryParse(text);
        return id != null && !text.startsWith(":") && StratagemValidator.validSoundId(id)
                ? DataResult.success(id) : DataResult.error(() -> "Invalid fire_sound ID: " + text);
    }

    public static final Codec<StratagemLaunchSpec> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Codec.INT.optionalFieldOf("spawn_height", DEFAULT.spawnHeight()).forGetter(StratagemLaunchSpec::spawnHeight),
            Codec.DOUBLE.optionalFieldOf("spawn_scatter", DEFAULT.spawnScatter()).forGetter(StratagemLaunchSpec::spawnScatter),
            Codec.FLOAT.optionalFieldOf("power", DEFAULT.power()).forGetter(StratagemLaunchSpec::power),
            Codec.FLOAT.optionalFieldOf("spread", DEFAULT.spread()).forGetter(StratagemLaunchSpec::spread),
            StratagemMotionMode.CODEC.optionalFieldOf("motion_mode", DEFAULT.motionMode()).forGetter(StratagemLaunchSpec::motionMode),
            Codec.BOOL.optionalFieldOf("smoke_trail", DEFAULT.smokeTrail()).forGetter(StratagemLaunchSpec::smokeTrail),
            Codec.BOOL.optionalFieldOf("no_ricochet", DEFAULT.noRicochet()).forGetter(StratagemLaunchSpec::noRicochet),
            StratagemImpactEffect.CODEC.optionalFieldOf("impact_effect", DEFAULT.impactEffect()).forGetter(StratagemLaunchSpec::impactEffect),
            Codec.FLOAT.optionalFieldOf("durability_mass").forGetter(StratagemLaunchSpec::durabilityMass),
            Codec.FLOAT.optionalFieldOf("penetration").forGetter(StratagemLaunchSpec::penetration),
            Codec.FLOAT.optionalFieldOf("toughness").forGetter(StratagemLaunchSpec::toughness),
            StratagemOriginLock.CODEC.optionalFieldOf("origin_lock", StratagemOriginLock.NONE).forGetter(StratagemLaunchSpec::originLock),
            SOUND_ID.optionalFieldOf("fire_sound").forGetter(StratagemLaunchSpec::fireSound)
    ).apply(instance, StratagemLaunchSpec::new));

    public static final StreamCodec<RegistryFriendlyByteBuf, StratagemLaunchSpec> STREAM_CODEC = new StreamCodec<>() {
        @Override
        public StratagemLaunchSpec decode(RegistryFriendlyByteBuf buf) {
            return new StratagemLaunchSpec(buf.readVarInt(), buf.readDouble(), buf.readFloat(), buf.readFloat(),
                    buf.readEnum(StratagemMotionMode.class), buf.readBoolean(), buf.readBoolean(), buf.readEnum(StratagemImpactEffect.class),
                    buf.readOptional(FriendlyByteBuf::readFloat), buf.readOptional(FriendlyByteBuf::readFloat),
                    buf.readOptional(FriendlyByteBuf::readFloat), buf.readEnum(StratagemOriginLock.class),
                    buf.readOptional(FriendlyByteBuf::readResourceLocation));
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
            buf.writeOptional(value.durabilityMass(), FriendlyByteBuf::writeFloat);
            buf.writeOptional(value.penetration(), FriendlyByteBuf::writeFloat);
            buf.writeOptional(value.toughness(), FriendlyByteBuf::writeFloat);
            buf.writeEnum(value.originLock());
            buf.writeOptional(value.fireSound(), FriendlyByteBuf::writeResourceLocation);
        }
    };

    public static StratagemLaunchSpec legacy(StratagemArtilleryEntry entry) {
        return new StratagemLaunchSpec(entry.spawnHeight(), entry.spawnScatter(), entry.power(), entry.spread());
    }

    public StratagemLaunchSpec withLaunchParameters(int height, double scatter, float power, float spread) {
        return new StratagemLaunchSpec(height, scatter, power, spread, motionMode, smokeTrail, noRicochet, impactEffect,
                durabilityMass, penetration, toughness, originLock, fireSound);
    }

    public StratagemLaunchSpec withModifiers(StratagemMotionMode mode, boolean trail, boolean noBounce, StratagemImpactEffect effect) {
        return new StratagemLaunchSpec(spawnHeight, spawnScatter, power, spread, mode, trail, noBounce, effect,
                durabilityMass, penetration, toughness, originLock, fireSound);
    }

    public StratagemLaunchSpec withBallistics(Optional<Float> mass, Optional<Float> penetration, Optional<Float> toughness) {
        return new StratagemLaunchSpec(spawnHeight, spawnScatter, power, spread, motionMode, smokeTrail, noRicochet, impactEffect,
                mass, penetration, toughness, originLock, fireSound);
    }

    public StratagemLaunchSpec withOriginLock(StratagemOriginLock lock) {
        return new StratagemLaunchSpec(spawnHeight, spawnScatter, power, spread, motionMode, smokeTrail, noRicochet, impactEffect,
                durabilityMass, penetration, toughness, lock, fireSound);
    }

    public StratagemLaunchSpec withFireSound(Optional<ResourceLocation> sound) {
        return new StratagemLaunchSpec(spawnHeight, spawnScatter, power, spread, motionMode, smokeTrail, noRicochet, impactEffect,
                durabilityMass, penetration, toughness, originLock, sound);
    }

    public StratagemLaunchSpec normalized() {
        return this;
    }
}
