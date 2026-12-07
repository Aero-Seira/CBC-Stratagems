package com.aeroseira.cbcstratagems;

import com.aeroseira.cbcstratagems.network.ClientboundStratagemWorldSoundPacket;
import com.mojang.authlib.GameProfile;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;

/** Capture the actual recipient's payloads without creating player chunk tickets. */
public final class AudioObserver implements AutoCloseable {
    private final FakePlayer player;

    public static void capture(ServerPlayer player, Consumer<CustomPacketPayload> receive) {
        player.connection = new ServerGamePacketListenerImpl(player.serverLevel().getServer(),
                new Connection(PacketFlow.SERVERBOUND), player, CommonListenerCookie.createInitial(player.getGameProfile(), false)) {
            @Override public void send(Packet<?> packet) {
                if (packet instanceof ClientboundCustomPayloadPacket custom) receive.accept(custom.payload());
            }
        };
    }

    public AudioObserver(ServerLevel level, Vec3 pos, Consumer<ClientboundStratagemWorldSoundPacket> receive) {
        player = new FakePlayer(level, new GameProfile(UUID.randomUUID(), "AudioObserver"));
        player.setPos(pos);
        capture(player, payload -> {
            if (payload instanceof ClientboundStratagemWorldSoundPacket sound) receive.accept(sound);
        });
        level.players().add(player);
    }

    @Override public void close() { player.serverLevel().players().remove(player); }
}
