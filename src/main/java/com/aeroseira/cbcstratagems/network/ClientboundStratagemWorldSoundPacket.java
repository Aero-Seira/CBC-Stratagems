package com.aeroseira.cbcstratagems.network;

import com.aeroseira.cbcstratagems.CBCStratagems;
import com.aeroseira.cbcstratagems.stratagem.WorldSoundCurve;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;

public record ClientboundStratagemWorldSoundPacket(ResourceLocation sound, Vec3 pos, WorldSoundCurve profile,
        float pitch) implements CustomPacketPayload {
    public static final Type<ClientboundStratagemWorldSoundPacket> TYPE = new Type<>(CBCStratagems.id("world_sound"));
    public static final StreamCodec<RegistryFriendlyByteBuf, ClientboundStratagemWorldSoundPacket> CODEC = StreamCodec.of(
            (buf, cue) -> {
                buf.writeResourceLocation(cue.sound);
                buf.writeVec3(cue.pos);
                buf.writeEnum(cue.profile);
                buf.writeFloat(cue.pitch);
            }, buf -> new ClientboundStratagemWorldSoundPacket(buf.readResourceLocation(), buf.readVec3(),
                    buf.readEnum(WorldSoundCurve.class), buf.readFloat()));

    public void send(ServerLevel level) {
        for (var player : level.players()) {
            if (player.getEyePosition().distanceToSqr(pos) < profile.radius * profile.radius)
                PacketDistributor.sendToPlayer(player, this);
        }
    }

    @Override public Type<ClientboundStratagemWorldSoundPacket> type() { return TYPE; }
}
