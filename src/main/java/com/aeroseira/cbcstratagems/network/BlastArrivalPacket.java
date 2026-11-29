// SPDX-License-Identifier: MIT
package com.aeroseira.cbcstratagems.network;

import com.aeroseira.cbcstratagems.CBCStratagems;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Observer-specific Mach crossing, in game ticks since the authoritative emission. */
public record BlastArrivalPacket(long blastId, int age) implements CustomPacketPayload {
    public static final Type<BlastArrivalPacket> TYPE = new Type<>(CBCStratagems.id("blast_arrival"));
    public static final StreamCodec<RegistryFriendlyByteBuf, BlastArrivalPacket> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_LONG, BlastArrivalPacket::blastId, ByteBufCodecs.VAR_INT, BlastArrivalPacket::age,
            BlastArrivalPacket::new);

    public BlastArrivalPacket {
        if (blastId <= 0 || age < 0) throw new IllegalArgumentException("Invalid blast crossing");
    }

    @Override public Type<BlastArrivalPacket> type() { return TYPE; }
}
