package com.aeroseira.cbcstratagems.network;

import com.aeroseira.cbcstratagems.CBCStratagems;
import com.aeroseira.cbcstratagems.stratagem.StrikeImpactVfxPreset;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import java.util.Optional;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;

public record ClientboundStratagemImpactFxPacket(
        double x,
        double y,
        double z,
        float intensity,
        StrikeImpactVfxPreset preset,
        long emissionTick,
        long variationSeed,
        double radiusScale,
        long blastId,
        float groundClearance, Optional<ResourceLocation> explosionSound)
        implements CustomPacketPayload {
    public static final Type<ClientboundStratagemImpactFxPacket> TYPE = new Type<>(CBCStratagems.id("impact_fx"));
    public static final StreamCodec<RegistryFriendlyByteBuf, ClientboundStratagemImpactFxPacket> STREAM_CODEC =
            StreamCodec.of(
                    (buf, fx) -> {
                        buf.writeDouble(fx.x).writeDouble(fx.y).writeDouble(fx.z);
                        buf.writeByte(Math.round(255 * fx.intensity)).writeByte(fx.preset.id);
                        buf.writeLong(fx.emissionTick)
                                .writeLong(fx.variationSeed)
                                .writeDouble(fx.radiusScale)
                                .writeLong(fx.blastId).writeFloat(fx.groundClearance);
                        buf.writeOptional(fx.explosionSound, FriendlyByteBuf::writeResourceLocation);
                    },
                    buf -> new ClientboundStratagemImpactFxPacket(
                            buf.readDouble(),
                            buf.readDouble(),
                            buf.readDouble(),
                            buf.readUnsignedByte() / 255f,
                            StrikeImpactVfxPreset.fromId(buf.readUnsignedByte()),
                            buf.readLong(),
                            buf.readLong(),
                            buf.readDouble(),
                            buf.readLong(),
                            buf.readFloat(), buf.readOptional(FriendlyByteBuf::readResourceLocation)));

    public ClientboundStratagemImpactFxPacket(double x, double y, double z, float intensity,
            StrikeImpactVfxPreset preset, long emissionTick, long variationSeed, double radiusScale,
            long blastId, float groundClearance) {
        this(x, y, z, intensity, preset, emissionTick, variationSeed, radiusScale, blastId, groundClearance, Optional.empty());
    }

    public ClientboundStratagemImpactFxPacket {
        if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z) || !Float.isFinite(intensity))
            throw new IllegalArgumentException("Non-finite impact");
        if (!Double.isFinite(radiusScale) || radiusScale <= 0 || emissionTick < -1)
            throw new IllegalArgumentException("Invalid impact timing or scale");
        if ((emissionTick < 0) != (blastId == 0)) throw new IllegalArgumentException("Impact ID and timing disagree");
        if (groundClearance < 0) throw new IllegalArgumentException("Negative ground clearance");
        intensity = Math.clamp(intensity, 0f, 1f);
    }

    public ClientboundStratagemImpactFxPacket(
            double x, double y, double z, float intensity, StrikeImpactVfxPreset preset) {
        this(x, y, z, intensity, preset, -1, 0, 1, 0, Float.NaN);
    }

    public static void broadcast(ServerLevel level, Vec3 pos, StrikeImpactVfxPreset preset) {
        new ClientboundStratagemImpactFxPacket(pos.x, pos.y, pos.z, preset.intensity, preset).broadcast(level);
    }

    public void broadcast(ServerLevel level) {
        PacketDistributor.sendToPlayersNear(
                level, null, x, y, z, preset.broadcastRadius() * Math.max(1, radiusScale), this);
    }

    @Override
    public Type<ClientboundStratagemImpactFxPacket> type() {
        return TYPE;
    }
}
