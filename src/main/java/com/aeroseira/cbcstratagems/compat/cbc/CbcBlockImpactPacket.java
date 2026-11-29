package com.aeroseira.cbcstratagems.compat.cbc;

import com.aeroseira.cbcstratagems.CBCStratagems;
import com.aeroseira.cbcstratagems.stratagem.StratagemImpactEffect;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import rbasamoyai.createbigcannons.network.ClientboundPlayBlockHitEffectPacket;

/** The projectile may already be gone when the client receives its block hit. */
public record CbcBlockImpactPacket(ClientboundPlayBlockHitEffectPacket hit, StratagemImpactEffect effect) implements CustomPacketPayload {
    public static final Type<CbcBlockImpactPacket> TYPE = new Type<>(CBCStratagems.id("cbc_block_impact"));
    public static final StreamCodec<RegistryFriendlyByteBuf, CbcBlockImpactPacket> STREAM_CODEC = StreamCodec.composite(
            ClientboundPlayBlockHitEffectPacket.STREAM_CODEC, CbcBlockImpactPacket::hit,
            StreamCodec.of((buf, effect) -> buf.writeEnum(effect), buf -> buf.readEnum(StratagemImpactEffect.class)),
            CbcBlockImpactPacket::effect, CbcBlockImpactPacket::new);

    public static void register(PayloadRegistrar registrar) {
        registrar.playToClient(TYPE, STREAM_CODEC, (payload, context) -> context.enqueueWork(() -> CbcBlockImpactClient.play(payload)));
    }

    @Override
    public Type<CbcBlockImpactPacket> type() {
        return TYPE;
    }
}
