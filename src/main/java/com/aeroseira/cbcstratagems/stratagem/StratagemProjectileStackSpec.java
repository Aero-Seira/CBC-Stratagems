package com.aeroseira.cbcstratagems.stratagem;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.netty.buffer.ByteBuf;
import java.util.List;
import java.util.Optional;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;

public record StratagemProjectileStackSpec(
        ResourceLocation id,
        int count,
        Optional<FuzeSpec> fuze,
        Optional<TracerSpec> tracer,
        Optional<FluidSpec> fluid
) {
    public static final Codec<StratagemProjectileStackSpec> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            ResourceLocation.CODEC.fieldOf("id").forGetter(StratagemProjectileStackSpec::id),
            Codec.INT.optionalFieldOf("count", 1).forGetter(StratagemProjectileStackSpec::count),
            FuzeSpec.CODEC.optionalFieldOf("fuze").forGetter(StratagemProjectileStackSpec::fuze),
            TracerSpec.CODEC.optionalFieldOf("tracer").forGetter(StratagemProjectileStackSpec::tracer),
            FluidSpec.CODEC.optionalFieldOf("fluid").forGetter(StratagemProjectileStackSpec::fluid)
    ).apply(instance, StratagemProjectileStackSpec::new));

    public static final StreamCodec<RegistryFriendlyByteBuf, StratagemProjectileStackSpec> STREAM_CODEC = StreamCodec.composite(
            ResourceLocation.STREAM_CODEC,
            StratagemProjectileStackSpec::id,
            ByteBufCodecs.VAR_INT,
            StratagemProjectileStackSpec::count,
            ByteBufCodecs.optional(FuzeSpec.STREAM_CODEC),
            StratagemProjectileStackSpec::fuze,
            ByteBufCodecs.optional(TracerSpec.STREAM_CODEC),
            StratagemProjectileStackSpec::tracer,
            ByteBufCodecs.optional(FluidSpec.STREAM_CODEC),
            StratagemProjectileStackSpec::fluid,
            StratagemProjectileStackSpec::new
    );

    public static StratagemProjectileStackSpec legacy(StratagemProjectileSpec spec) {
        return new StratagemProjectileStackSpec(spec.id(), spec.count(), Optional.empty(), Optional.empty(), Optional.empty());
    }

    public StratagemProjectileStackSpec normalized() {
        return new StratagemProjectileStackSpec(id, count, fuze, tracer, fluid);
    }

    public record FuzeSpec(ResourceLocation id, Optional<Integer> timerTicks, Optional<Integer> detonationDistance) {
        public static final Codec<FuzeSpec> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                ResourceLocation.CODEC.fieldOf("id").forGetter(FuzeSpec::id),
                Codec.INT.optionalFieldOf("timer_ticks").forGetter(FuzeSpec::timerTicks),
                Codec.INT.optionalFieldOf("detonation_distance").forGetter(FuzeSpec::detonationDistance)
        ).apply(instance, FuzeSpec::new));

        public static final StreamCodec<RegistryFriendlyByteBuf, FuzeSpec> STREAM_CODEC = StreamCodec.composite(
                ResourceLocation.STREAM_CODEC,
                FuzeSpec::id,
                ByteBufCodecs.optional(ByteBufCodecs.VAR_INT),
                FuzeSpec::timerTicks,
                ByteBufCodecs.optional(ByteBufCodecs.VAR_INT),
                FuzeSpec::detonationDistance,
                FuzeSpec::new
        );
    }

    public record TracerSpec(ResourceLocation id) {
        public static final Codec<TracerSpec> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                ResourceLocation.CODEC.fieldOf("id").forGetter(TracerSpec::id)
        ).apply(instance, TracerSpec::new));

        public static final StreamCodec<ByteBuf, TracerSpec> STREAM_CODEC = ResourceLocation.STREAM_CODEC.map(
                TracerSpec::new,
                TracerSpec::id
        );
    }

    public record FluidSpec(ResourceLocation id, int amount, Optional<ResourceLocation> potion, Optional<String> bottleType) {
        public static final String DEFAULT_BOTTLE_TYPE = "regular";
        public static final List<String> BOTTLE_TYPES = List.of(DEFAULT_BOTTLE_TYPE, "splash", "lingering");

        public FluidSpec(ResourceLocation id, int amount) {
            this(id, amount, Optional.empty(), Optional.empty());
        }

        public static final Codec<FluidSpec> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                ResourceLocation.CODEC.fieldOf("id").forGetter(FluidSpec::id),
                Codec.INT.fieldOf("amount").forGetter(FluidSpec::amount),
                ResourceLocation.CODEC.optionalFieldOf("potion").forGetter(FluidSpec::potion),
                Codec.STRING.optionalFieldOf("bottle_type").forGetter(FluidSpec::bottleType)
        ).apply(instance, FluidSpec::new));

        public static final StreamCodec<RegistryFriendlyByteBuf, FluidSpec> STREAM_CODEC = StreamCodec.composite(
                ResourceLocation.STREAM_CODEC,
                FluidSpec::id,
                ByteBufCodecs.VAR_INT,
                FluidSpec::amount,
                ByteBufCodecs.optional(ResourceLocation.STREAM_CODEC),
                FluidSpec::potion,
                ByteBufCodecs.optional(ByteBufCodecs.STRING_UTF8),
                FluidSpec::bottleType,
                FluidSpec::new
        );
    }
}
