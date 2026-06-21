package com.aeroseira.cbcstratagems.stratagem;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;

public record StratagemTerminalEntry(
        ResourceLocation id,
        Component name,
        ResourceLocation icon,
        boolean custom,
        boolean disabled
) {
    public static final StreamCodec<RegistryFriendlyByteBuf, StratagemTerminalEntry> STREAM_CODEC = StreamCodec.composite(
            ResourceLocation.STREAM_CODEC,
            StratagemTerminalEntry::id,
            ComponentSerialization.STREAM_CODEC,
            StratagemTerminalEntry::name,
            ResourceLocation.STREAM_CODEC,
            StratagemTerminalEntry::icon,
            ByteBufCodecs.BOOL,
            StratagemTerminalEntry::custom,
            ByteBufCodecs.BOOL,
            StratagemTerminalEntry::disabled,
            StratagemTerminalEntry::new
    );

    public static StratagemTerminalEntry builtin(StratagemDefinitionSummary definition) {
        return new StratagemTerminalEntry(definition.id(), definition.name(), definition.icon(), false, false);
    }

    public static StratagemTerminalEntry fromDefinition(StratagemDefinition definition, boolean custom, boolean disabled) {
        return new StratagemTerminalEntry(definition.id(), definition.name(), definition.icon(), custom, disabled);
    }
}
