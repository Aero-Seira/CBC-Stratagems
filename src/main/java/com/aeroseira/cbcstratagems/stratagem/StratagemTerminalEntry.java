package com.aeroseira.cbcstratagems.stratagem;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;

public record StratagemTerminalEntry(
        StratagemDefinitionSummary definition,
        boolean custom,
        boolean disabled
) {
    public static final StreamCodec<RegistryFriendlyByteBuf, StratagemTerminalEntry> STREAM_CODEC = StreamCodec.composite(
            StratagemDefinitionSummary.STREAM_CODEC,
            StratagemTerminalEntry::definition,
            ByteBufCodecs.BOOL,
            StratagemTerminalEntry::custom,
            ByteBufCodecs.BOOL,
            StratagemTerminalEntry::disabled,
            StratagemTerminalEntry::new
    );

    public ResourceLocation id() {
        return definition.id();
    }

    public net.minecraft.network.chat.Component name() {
        return definition.name();
    }

    public ResourceLocation icon() {
        return definition.icon();
    }

    public static StratagemTerminalEntry builtin(StratagemDefinitionSummary definition) {
        return new StratagemTerminalEntry(definition, false, false);
    }

    public static StratagemTerminalEntry fromDefinition(StratagemDefinition definition, boolean custom, boolean disabled) {
        return new StratagemTerminalEntry(definition.summary(), custom, disabled);
    }
}
