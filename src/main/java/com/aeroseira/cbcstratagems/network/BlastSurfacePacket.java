package com.aeroseira.cbcstratagems.network;

import com.aeroseira.cbcstratagems.CBCStratagems;
import java.util.List;
import net.minecraft.core.Direction;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.world.level.ChunkPos;

/** A complete replacement for the sparse anchors of one blast in one tracked chunk. */
public record BlastSurfacePacket(long blastId, ChunkPos chunk, int revision, long commitTick, List<Anchor> anchors)
        implements CustomPacketPayload {
    public record Anchor(int localXZ, double y, Direction face, boolean liquid, int progress) {
        public Anchor {
            if ((localXZ & ~255) != 0 || !Double.isFinite(y) || (progress & ~255) != 0)
                throw new IllegalArgumentException("Invalid surface anchor");
        }
    }

    public BlastSurfacePacket {
        anchors = List.copyOf(anchors);
        if (blastId == 0 || revision <= 0 || anchors.size() > 32)
            throw new IllegalArgumentException("Invalid surface revision");
    }

    public static final Type<BlastSurfacePacket> TYPE = new Type<>(CBCStratagems.id("blast_surface"));
    public static final StreamCodec<RegistryFriendlyByteBuf, BlastSurfacePacket> STREAM_CODEC = StreamCodec.of(
            (buf, p) -> {
                buf.writeLong(p.blastId)
                        .writeLong(p.chunk.toLong())
                        .writeVarInt(p.revision)
                        .writeLong(p.commitTick);
                buf.writeCollection(p.anchors, (b, a) -> {
                    b.writeByte(a.localXZ).writeDouble(a.y);
                    b.writeEnum(a.face).writeBoolean(a.liquid).writeByte(a.progress);
                });
            },
            buf -> new BlastSurfacePacket(
                    buf.readLong(),
                    new ChunkPos(buf.readLong()),
                    buf.readVarInt(),
                    buf.readLong(),
                    buf.readCollection(
                            net.minecraft.network.FriendlyByteBuf.limitValue(java.util.ArrayList::new, 32),
                            b -> new Anchor(
                                    b.readUnsignedByte(),
                                    b.readDouble(),
                                    b.readEnum(Direction.class),
                                    b.readBoolean(),
                                    b.readUnsignedByte()))));

    public Type<BlastSurfacePacket> type() {
        return TYPE;
    }
}
