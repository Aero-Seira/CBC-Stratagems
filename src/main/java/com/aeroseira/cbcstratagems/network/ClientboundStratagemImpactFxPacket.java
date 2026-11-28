package com.aeroseira.cbcstratagems.network;

import com.aeroseira.cbcstratagems.CBCStratagems;
import com.aeroseira.cbcstratagems.stratagem.StrikeImpactVfxPreset;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;

public record ClientboundStratagemImpactFxPacket(double x, double y, double z, float intensity,
        StrikeImpactVfxPreset preset) implements CustomPacketPayload {
    public static final Type<ClientboundStratagemImpactFxPacket> TYPE = new Type<>(CBCStratagems.id("impact_fx"));
    public static final StreamCodec<RegistryFriendlyByteBuf, ClientboundStratagemImpactFxPacket> STREAM_CODEC =
            StreamCodec.of((buf, fx) -> {
                buf.writeDouble(fx.x).writeDouble(fx.y).writeDouble(fx.z);
                buf.writeByte(Math.round(255 * fx.intensity)).writeByte(fx.preset.id);
            }, buf -> new ClientboundStratagemImpactFxPacket(buf.readDouble(), buf.readDouble(), buf.readDouble(),
                    buf.readUnsignedByte() / 255f, StrikeImpactVfxPreset.fromId(buf.readUnsignedByte())));

    public ClientboundStratagemImpactFxPacket {
        if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z) || !Float.isFinite(intensity))
            throw new IllegalArgumentException("Non-finite impact");
        intensity = Math.clamp(intensity, 0f, 1f);
    }

    public static void broadcast(ServerLevel level, Vec3 pos, StrikeImpactVfxPreset preset) {
        PacketDistributor.sendToPlayersNear(level, null, pos.x, pos.y, pos.z, preset.broadcastRadius(),
                new ClientboundStratagemImpactFxPacket(pos.x, pos.y, pos.z, preset.intensity, preset));
    }

    @Override
    public Type<ClientboundStratagemImpactFxPacket> type() {
        return TYPE;
    }
}
