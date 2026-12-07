package com.aeroseira.cbcstratagems.network;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.*;

import com.aeroseira.cbcstratagems.CBCStratagems;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;

class UiSoundPacketTest {
    @ParameterizedTest
    @CsvSource({"beacon_throw,.8", "beacon_land,1", "strike_start,1", "strike_denied,.8"})
    void sendsOnlyToOwnerConnection(String name, float volume) {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
        var owner = mock(ServerPlayer.class);
        owner.connection = mock(ServerGamePacketListenerImpl.class);
        var sound = CBCStratagems.id(name);
        ClientboundStratagemUiSoundPacket.send(owner, sound, volume);
        var sent = ArgumentCaptor.forClass(ClientboundCustomPayloadPacket.class);
        verify(owner.connection).send(sent.capture());
        assertEquals(new ClientboundStratagemUiSoundPacket(sound, volume), sent.getValue().payload());
        verifyNoMoreInteractions(owner, owner.connection);
    }
}
