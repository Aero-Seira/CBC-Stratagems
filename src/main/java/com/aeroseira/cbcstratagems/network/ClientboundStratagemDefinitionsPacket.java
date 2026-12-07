package com.aeroseira.cbcstratagems.network;

import com.aeroseira.cbcstratagems.CBCStratagems;
import com.aeroseira.cbcstratagems.stratagem.StratagemTerminalEntry;
import java.util.List;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

public record ClientboundStratagemDefinitionsPacket(List<StratagemTerminalEntry> entries) implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<ClientboundStratagemDefinitionsPacket> TYPE =
            new CustomPacketPayload.Type<>(CBCStratagems.id("stratagem_definitions"));

    public static final StreamCodec<RegistryFriendlyByteBuf, ClientboundStratagemDefinitionsPacket> STREAM_CODEC =
            StratagemTerminalEntry.STREAM_CODEC
                    .apply(ByteBufCodecs.list())
                    .map(ClientboundStratagemDefinitionsPacket::new, ClientboundStratagemDefinitionsPacket::entries);

    public ClientboundStratagemDefinitionsPacket {
        entries = List.copyOf(entries);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
