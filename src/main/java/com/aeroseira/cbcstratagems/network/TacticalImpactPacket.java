package com.aeroseira.cbcstratagems.network;

import com.aeroseira.cbcstratagems.CBCStratagems;
import com.aeroseira.cbcstratagems.stratagem.WorldSoundCurve;
import java.util.List;
import java.util.Optional;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;

/** Airburst mask bits identify terrain and entity contacts among the sampled endpoints. */
public record TacticalImpactPacket(Kind kind, Vec3 center, List<Vec3> points, int delay, long contactMask, long entityMask,
        Optional<ResourceLocation> explosionSound) implements CustomPacketPayload {
    public TacticalImpactPacket(Kind kind, Vec3 center, List<Vec3> points, int delay) {
        this(kind, center, points, delay, 0L, 0L, Optional.empty());
    }

    public TacticalImpactPacket(Kind kind, Vec3 center, List<Vec3> points, int delay, long contactMask) {
        this(kind, center, points, delay, contactMask, 0L, Optional.empty());
    }

    public TacticalImpactPacket {
        points = List.copyOf(points);
        if ((entityMask & ~contactMask) != 0 || points.size() > 64 || delay < 0 || delay > 16 || kind == Kind.RAIL && points.size() != 1)
            throw new IllegalArgumentException("Invalid tactical impact geometry or timing");
    }

    public int contactArrival(int index, long start) {
        Vec3 point = points.get(index);
        if (Math.abs(center.y - point.y) <= 24) return 0;
        double ticks = Math.min(3, center.distanceTo(point) / 90.0);
        // Stochastic rounding preserves mean flight time without delaying every short ray.
        int hash = net.minecraft.util.Mth.murmurHash3Mixer(index ^ Long.hashCode(start));
        double fraction = Integer.toUnsignedLong(hash) * 0x1.0p-32;
        return (int)Math.floor(ticks + fraction);
    }

    public enum Kind { DISPERSION, BOMBLET, AIRBURST, RAIL, STRAFE;

        public WorldSoundCurve soundProfile() {
            return switch (this) {
                case DISPERSION, AIRBURST -> WorldSoundCurve.AIRBURST;
                case BOMBLET -> WorldSoundCurve.BOMBLET;
                case RAIL -> WorldSoundCurve.RAIL;
                case STRAFE -> WorldSoundCurve.STRAFE;
            };
        }
    }
    public static final Type<TacticalImpactPacket> TYPE = new Type<>(CBCStratagems.id("tactical_impact"));
    public static final StreamCodec<RegistryFriendlyByteBuf, TacticalImpactPacket> CODEC = StreamCodec.of(
            (buf, p) -> {
                buf.writeEnum(p.kind).writeVec3(p.center);
                buf.writeCollection(p.points, (b, point) -> b.writeVec3(point));
                buf.writeVarInt(p.delay);
                if (p.kind == Kind.AIRBURST) buf.writeLong(p.contactMask).writeLong(p.entityMask);
                buf.writeOptional(p.explosionSound, FriendlyByteBuf::writeResourceLocation);
            }, buf -> {
                var kind = buf.readEnum(Kind.class);
                return new TacticalImpactPacket(kind, buf.readVec3(),
                    buf.readCollection(net.minecraft.network.FriendlyByteBuf.limitValue(java.util.ArrayList::new, 64), b -> b.readVec3()), buf.readVarInt(),
                        kind == Kind.AIRBURST ? buf.readLong() : 0L, kind == Kind.AIRBURST ? buf.readLong() : 0L, buf.readOptional(FriendlyByteBuf::readResourceLocation));
            });

    public void send(ServerLevel level) {
        PacketDistributor.sendToPlayersNear(level, null, center.x, center.y, center.z, Math.max(384, kind.soundProfile().radius), this);
    }

    @Override public Type<TacticalImpactPacket> type() { return TYPE; }
}
