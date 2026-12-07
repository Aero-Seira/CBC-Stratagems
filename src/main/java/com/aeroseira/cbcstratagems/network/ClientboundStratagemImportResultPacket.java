package com.aeroseira.cbcstratagems.network;

import com.aeroseira.cbcstratagems.CBCStratagems;
import java.util.List;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

public record ClientboundStratagemImportResultPacket(int importedCount, int failedCount,
        List<ResourceLocation> importedIds, List<Component> errors) implements CustomPacketPayload {
    public static final Type<ClientboundStratagemImportResultPacket> TYPE = new Type<>(CBCStratagems.id("stratagem_import_result"));
    public static final StreamCodec<RegistryFriendlyByteBuf, ClientboundStratagemImportResultPacket> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, ClientboundStratagemImportResultPacket::importedCount,
            ByteBufCodecs.VAR_INT, ClientboundStratagemImportResultPacket::failedCount,
            ResourceLocation.STREAM_CODEC.apply(ByteBufCodecs.list(64)), ClientboundStratagemImportResultPacket::importedIds,
            ComponentSerialization.STREAM_CODEC.apply(ByteBufCodecs.list(64)), ClientboundStratagemImportResultPacket::errors,
            ClientboundStratagemImportResultPacket::new);

    public Component summary() {
        return Component.translatable("message.cbc_stratagems.import.summary", importedCount, failedCount);
    }

    @Override
    public Type<ClientboundStratagemImportResultPacket> type() { return TYPE; }
}
