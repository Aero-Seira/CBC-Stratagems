package com.aeroseira.cbcstratagems.network;

import com.aeroseira.cbcstratagems.CBCStratagems;
import com.aeroseira.cbcstratagems.registry.ModConfigs;
import com.aeroseira.cbcstratagems.stratagem.StratagemRegistry;
import com.aeroseira.cbcstratagems.stratagem.StratagemTerminalEntry;
import java.util.List;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;

public record ClientboundOpenStratagemTerminalPacket(
        List<StratagemTerminalEntry> entries,
        boolean canCustomize
) implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<ClientboundOpenStratagemTerminalPacket> TYPE =
            new CustomPacketPayload.Type<>(CBCStratagems.id("open_stratagem_terminal"));

    public static final StreamCodec<RegistryFriendlyByteBuf, ClientboundOpenStratagemTerminalPacket> STREAM_CODEC = StreamCodec.composite(
            StratagemTerminalEntry.STREAM_CODEC.apply(ByteBufCodecs.list()),
            ClientboundOpenStratagemTerminalPacket::entries,
            ByteBufCodecs.BOOL,
            ClientboundOpenStratagemTerminalPacket::canCustomize,
            ClientboundOpenStratagemTerminalPacket::new
    );

    public ClientboundOpenStratagemTerminalPacket {
        entries = List.copyOf(entries);
    }

    public static ClientboundOpenStratagemTerminalPacket create(ServerPlayer player) {
        return new ClientboundOpenStratagemTerminalPacket(
                StratagemRegistry.terminalEntries(),
                ModConfigs.canCustomize(player.getAbilities().instabuild)
        );
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
