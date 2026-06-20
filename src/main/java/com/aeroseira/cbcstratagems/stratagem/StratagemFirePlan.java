package com.aeroseira.cbcstratagems.stratagem;

import com.aeroseira.cbcstratagems.CBCStratagems;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.mojang.serialization.Codec;
import com.mojang.serialization.JsonOps;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.List;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

public record StratagemFirePlan(StratagemFirePlanType type, List<StratagemFirePhase> phases) {
    public static final Codec<StratagemFirePlan> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            StratagemFirePlanType.CODEC.optionalFieldOf("type", StratagemFirePlanType.INSTANT).forGetter(StratagemFirePlan::type),
            StratagemFirePhase.CODEC.listOf().fieldOf("phases").forGetter(StratagemFirePlan::phases)
    ).apply(instance, StratagemFirePlan::new));
    public static final StreamCodec<RegistryFriendlyByteBuf, StratagemFirePlan> STREAM_CODEC = new StreamCodec<>() {
        @Override
        public StratagemFirePlan decode(RegistryFriendlyByteBuf buffer) {
            return decodeNetwork(ByteBufCodecs.STRING_UTF8.decode(buffer));
        }

        @Override
        public void encode(RegistryFriendlyByteBuf buffer, StratagemFirePlan value) {
            ByteBufCodecs.STRING_UTF8.encode(buffer, encodeNetwork(value));
        }
    };

    public StratagemFirePlan {
        phases = List.copyOf(phases);
    }

    public static StratagemFirePlan legacy(List<StratagemArtilleryEntry> artillery) {
        return new StratagemFirePlan(StratagemFirePlanType.INSTANT, List.of(new StratagemFirePhase(
                0,
                1,
                0,
                artillery.stream().map(StratagemFireEntry::legacy).toList()
        )));
    }

    public StratagemFirePlan normalized() {
        return new StratagemFirePlan(type, phases.stream().map(StratagemFirePhase::normalized).toList());
    }

    private static StratagemFirePlan decodeNetwork(String encoded) {
        try {
            JsonElement json = JsonParser.parseString(encoded);
            return CODEC.parse(JsonOps.INSTANCE, json)
                    .resultOrPartial(message -> CBCStratagems.LOGGER.warn("Failed to decode synced stratagem fire plan: {}", message))
                    .map(StratagemFirePlan::normalized)
                    .orElseGet(StratagemFirePlan::empty);
        } catch (RuntimeException exception) {
            CBCStratagems.LOGGER.warn("Failed to decode synced stratagem fire plan JSON", exception);
            return empty();
        }
    }

    private static String encodeNetwork(StratagemFirePlan firePlan) {
        return CODEC.encodeStart(JsonOps.INSTANCE, firePlan.normalized())
                .resultOrPartial(message -> CBCStratagems.LOGGER.warn("Failed to encode synced stratagem fire plan: {}", message))
                .map(JsonElement::toString)
                .orElse("{\"type\":\"instant\",\"phases\":[]}");
    }

    private static StratagemFirePlan empty() {
        return new StratagemFirePlan(StratagemFirePlanType.INSTANT, List.of());
    }
}
