package com.aeroseira.cbcstratagems.registry;

import com.aeroseira.cbcstratagems.CBCStratagems;
import com.aeroseira.cbcstratagems.client.StratagemClientState;
import com.aeroseira.cbcstratagems.client.StratagemInputClient;
import com.aeroseira.cbcstratagems.client.StratagemNotificationAudio;
import com.aeroseira.cbcstratagems.client.vfx.StrikeImpactVfx;
import com.aeroseira.cbcstratagems.client.vfx.TacticalImpactVfx;
import com.aeroseira.cbcstratagems.client.vfx.WorldStrikeAudio;
import com.aeroseira.cbcstratagems.compat.cbc.CbcBlockImpactPacket;
import com.aeroseira.cbcstratagems.compat.cbc.He120mmExplosionPacket;
import com.aeroseira.cbcstratagems.network.BlastArrivalPacket;
import com.aeroseira.cbcstratagems.network.BlastSurfacePacket;
import com.aeroseira.cbcstratagems.network.ClientboundOpenStratagemTerminalPacket;
import com.aeroseira.cbcstratagems.network.ClientboundPlayerStratagemDataPacket;
import com.aeroseira.cbcstratagems.network.ClientboundStratagemDefinitionsPacket;
import com.aeroseira.cbcstratagems.network.ClientboundStratagemImpactFxPacket;
import com.aeroseira.cbcstratagems.network.ClientboundStratagemImportResultPacket;
import com.aeroseira.cbcstratagems.network.ClientboundStratagemInputStatePacket;
import com.aeroseira.cbcstratagems.network.ClientboundStratagemSaveResultPacket;
import com.aeroseira.cbcstratagems.network.ClientboundStratagemUiSoundPacket;
import com.aeroseira.cbcstratagems.network.ClientboundStratagemWorldSoundPacket;
import com.aeroseira.cbcstratagems.network.ServerboundImportCustomStratagemsPacket;
import com.aeroseira.cbcstratagems.network.ServerboundSaveCustomStratagemPacket;
import com.aeroseira.cbcstratagems.network.ServerboundStratagemInputControlPacket;
import com.aeroseira.cbcstratagems.network.ServerboundStratagemInputPacket;
import com.aeroseira.cbcstratagems.network.ServerboundStratagemTerminalActionPacket;
import com.aeroseira.cbcstratagems.network.TacticalImpactPacket;
import com.aeroseira.cbcstratagems.stratagem.input.StratagemInputManager;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

public final class ModPackets {
    public static final String PROTOCOL_VERSION = "29";

    private ModPackets() {}

    public static void register(IEventBus modEventBus) {
        modEventBus.addListener(ModPackets::registerPayloadHandlers);
    }

    private static void registerPayloadHandlers(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar(CBCStratagems.MOD_ID).versioned(PROTOCOL_VERSION);
        registrar.playToClient(ClientboundStratagemUiSoundPacket.TYPE, ClientboundStratagemUiSoundPacket.CODEC,
                (cue, context) -> context.enqueueWork(() -> StratagemNotificationAudio.play(cue)));
        registrar.playToClient(ClientboundStratagemWorldSoundPacket.TYPE, ClientboundStratagemWorldSoundPacket.CODEC,
                (cue, context) -> context.enqueueWork(() -> WorldStrikeAudio.receive(cue)));
        CbcBlockImpactPacket.register(registrar);
        He120mmExplosionPacket.register(registrar);
        registrar.playToClient(ClientboundStratagemImportResultPacket.TYPE, ClientboundStratagemImportResultPacket.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(() -> StratagemClientState.handleImportResult(payload)));
        registrar.playToServer(ServerboundImportCustomStratagemsPacket.TYPE, ServerboundImportCustomStratagemsPacket.STREAM_CODEC,
                (payload, context) -> {
                    if (context.player() instanceof ServerPlayer player) {
                        context.enqueueWork(() -> ServerboundImportCustomStratagemsPacket.handle(player, payload));
                    }
                });
        registrar.playToClient(TacticalImpactPacket.TYPE, TacticalImpactPacket.CODEC,
                (payload, context) -> context.enqueueWork(() -> TacticalImpactVfx.start(payload)));
        registrar.playToClient(BlastArrivalPacket.TYPE, BlastArrivalPacket.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(() -> StrikeImpactVfx.arrival(payload)));
        registrar.playToClient(
                BlastSurfacePacket.TYPE,
                BlastSurfacePacket.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(() -> StrikeImpactVfx.surface(payload)));
        registrar.playToClient(
                ClientboundStratagemImpactFxPacket.TYPE,
                ClientboundStratagemImpactFxPacket.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(() -> StrikeImpactVfx.start(payload)));
        registrar.playToClient(
                ClientboundStratagemDefinitionsPacket.TYPE,
                ClientboundStratagemDefinitionsPacket.STREAM_CODEC,
                (payload, context) ->
                        context.enqueueWork(() -> StratagemClientState.replaceCatalog(payload.entries())));
        registrar.playToClient(
                ClientboundPlayerStratagemDataPacket.TYPE,
                ClientboundPlayerStratagemDataPacket.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(() -> StratagemClientState.replacePlayerData(payload.unlockedStratagems(), payload.cooldowns(), payload.noCooldown(), payload.allUnlocked()))
        );
        registrar.playToClient(
                ClientboundStratagemInputStatePacket.TYPE,
                ClientboundStratagemInputStatePacket.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(() -> StratagemInputClient.receiveInputState(payload))
        );
        registrar.playToClient(
                ClientboundStratagemSaveResultPacket.TYPE,
                ClientboundStratagemSaveResultPacket.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(() -> StratagemClientState.handleSaveResult(payload))
        );
        registrar.playToClient(
                ClientboundOpenStratagemTerminalPacket.TYPE,
                ClientboundOpenStratagemTerminalPacket.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(() -> StratagemClientState.openTerminal(payload.entries(), payload.canCustomize()))
        );
        registrar.playToServer(
                ServerboundStratagemInputControlPacket.TYPE,
                ServerboundStratagemInputControlPacket.STREAM_CODEC,
                (payload, context) -> {
                    if (context.player() instanceof ServerPlayer player) {
                        context.enqueueWork(() -> {
                            if (payload.active()) {
                                StratagemInputManager.start(player);
                            } else {
                                StratagemInputManager.cancel(player);
                            }
                        });
                    }
                }
        );
        registrar.playToServer(
                ServerboundStratagemInputPacket.TYPE,
                ServerboundStratagemInputPacket.STREAM_CODEC,
                (payload, context) -> {
                    if (context.player() instanceof ServerPlayer player) {
                        context.enqueueWork(() -> StratagemInputManager.handleInput(player, payload.direction(), payload.sequence()));
                    }
                }
        );
        registrar.playToServer(
                ServerboundStratagemTerminalActionPacket.TYPE,
                ServerboundStratagemTerminalActionPacket.STREAM_CODEC,
                (payload, context) -> {
                    if (context.player() instanceof ServerPlayer player) {
                        context.enqueueWork(() -> ServerboundStratagemTerminalActionPacket.handle(player, payload));
                    }
                }
        );
        registrar.playToServer(
                ServerboundSaveCustomStratagemPacket.TYPE,
                ServerboundSaveCustomStratagemPacket.STREAM_CODEC,
                (payload, context) -> {
                    if (context.player() instanceof ServerPlayer player) {
                        context.enqueueWork(() -> ServerboundSaveCustomStratagemPacket.handle(player, payload));
                    }
                }
        );
    }
}
