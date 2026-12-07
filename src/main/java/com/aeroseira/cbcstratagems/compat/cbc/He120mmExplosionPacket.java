package com.aeroseira.cbcstratagems.compat.cbc;

import com.aeroseira.cbcstratagems.CBCStratagems;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import rbasamoyai.createbigcannons.munitions.ShellExplosion;
import rbasamoyai.createbigcannons.network.ClientboundCBCExplodePacket;

/** CBC's per-viewer explosion data, identified on the wire even after the projectile despawns. */
public record He120mmExplosionPacket(ClientboundCBCExplodePacket explosion) implements CustomPacketPayload {
    public static final Type<He120mmExplosionPacket> TYPE = new Type<>(CBCStratagems.id("he_120mm_explosion"));
    public static final StreamCodec<RegistryFriendlyByteBuf, He120mmExplosionPacket> CODEC =
            ClientboundCBCExplodePacket.STREAM_CODEC.map(He120mmExplosionPacket::new, He120mmExplosionPacket::explosion);

    public static void register(PayloadRegistrar registrar) {
        registrar.playToClient(TYPE, CODEC, (packet, context) -> context.enqueueWork(() -> {
            var player = context.player();
            var blast = packet.explosion();
            new Effects(player.level(), blast).finalizeExplosion(true);
            player.setDeltaMovement(player.getDeltaMovement().add(blast.knockbackX(), blast.knockbackY(), blast.knockbackZ()));
        }));
    }

    public static final class Effects extends ShellExplosion {
        public Effects(Level level, ClientboundCBCExplodePacket packet) {
            super(level, packet);
        }
    }

    @Override public Type<He120mmExplosionPacket> type() { return TYPE; }
}
