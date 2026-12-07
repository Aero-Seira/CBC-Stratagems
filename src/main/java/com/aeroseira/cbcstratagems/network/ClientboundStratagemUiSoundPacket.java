package com.aeroseira.cbcstratagems.network;

import com.aeroseira.cbcstratagems.CBCStratagems;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;

public record ClientboundStratagemUiSoundPacket(ResourceLocation sound, float volume) implements CustomPacketPayload {
    public static final Type<ClientboundStratagemUiSoundPacket> TYPE = new Type<>(CBCStratagems.id("ui_sound"));
    public static final StreamCodec<RegistryFriendlyByteBuf, ClientboundStratagemUiSoundPacket> CODEC = StreamCodec.of(
            (buf, cue) -> buf.writeResourceLocation(cue.sound).writeFloat(cue.volume),
            buf -> new ClientboundStratagemUiSoundPacket(buf.readResourceLocation(), buf.readFloat()));

    public static void send(ServerPlayer owner, ResourceLocation sound, float volume) {
        PacketDistributor.sendToPlayer(owner, new ClientboundStratagemUiSoundPacket(sound, volume));
    }

    @Override public Type<ClientboundStratagemUiSoundPacket> type() { return TYPE; }
}
