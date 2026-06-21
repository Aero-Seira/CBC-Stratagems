package com.aeroseira.cbcstratagems.stratagem;

import java.util.List;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;

public record StratagemDefinitionSummary(
        ResourceLocation id,
        Component name,
        ResourceLocation icon,
        List<StratagemCommand> command,
        long cooldownTicks,
        int countdownTicks,
        StratagemFirePlan firePlan
) {
    public static final StreamCodec<RegistryFriendlyByteBuf, StratagemDefinitionSummary> STREAM_CODEC = new StreamCodec<>() {
        @Override
        public StratagemDefinitionSummary decode(RegistryFriendlyByteBuf buffer) {
            return new StratagemDefinitionSummary(
                    ResourceLocation.STREAM_CODEC.decode(buffer),
                    ComponentSerialization.STREAM_CODEC.decode(buffer),
                    ResourceLocation.STREAM_CODEC.decode(buffer),
                    StratagemCommand.STREAM_CODEC.apply(ByteBufCodecs.list()).decode(buffer),
                    ByteBufCodecs.VAR_LONG.decode(buffer),
                    ByteBufCodecs.VAR_INT.decode(buffer),
                    StratagemFirePlan.STREAM_CODEC.decode(buffer)
            );
        }

        @Override
        public void encode(RegistryFriendlyByteBuf buffer, StratagemDefinitionSummary value) {
            ResourceLocation.STREAM_CODEC.encode(buffer, value.id());
            ComponentSerialization.STREAM_CODEC.encode(buffer, value.name());
            ResourceLocation.STREAM_CODEC.encode(buffer, value.icon());
            StratagemCommand.STREAM_CODEC.apply(ByteBufCodecs.list()).encode(buffer, value.command());
            ByteBufCodecs.VAR_LONG.encode(buffer, value.cooldownTicks());
            ByteBufCodecs.VAR_INT.encode(buffer, value.countdownTicks());
            StratagemFirePlan.STREAM_CODEC.encode(buffer, value.firePlan());
        }
    };

    public StratagemDefinitionSummary {
        command = List.copyOf(command);
        firePlan = firePlan.normalized();
    }

    public StratagemDefinition definition() {
        return new StratagemDefinition(id, name, icon, command, cooldownTicks, countdownTicks, firePlan);
    }
}
