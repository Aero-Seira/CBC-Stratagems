package com.aeroseira.cbcstratagems.network;

import com.aeroseira.cbcstratagems.CBCStratagems;
import com.aeroseira.cbcstratagems.registry.ModConfigs;
import com.aeroseira.cbcstratagems.stratagem.StratagemCustomManager;
import com.aeroseira.cbcstratagems.stratagem.StratagemCustomManager.ActionResult;
import com.aeroseira.cbcstratagems.stratagem.StratagemCustomManager.ActionStatus;
import com.aeroseira.cbcstratagems.stratagem.StratagemDefinitionSummary;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;

public record ServerboundSaveCustomStratagemPacket(
        StratagemDefinitionSummary definition,
        boolean disabled,
        boolean overwrite
) implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<ServerboundSaveCustomStratagemPacket> TYPE =
            new CustomPacketPayload.Type<>(CBCStratagems.id("save_custom_stratagem"));

    public static final StreamCodec<RegistryFriendlyByteBuf, ServerboundSaveCustomStratagemPacket> STREAM_CODEC = StreamCodec.composite(
            StratagemDefinitionSummary.STREAM_CODEC,
            ServerboundSaveCustomStratagemPacket::definition,
            ByteBufCodecs.BOOL,
            ServerboundSaveCustomStratagemPacket::disabled,
            ByteBufCodecs.BOOL,
            ServerboundSaveCustomStratagemPacket::overwrite,
            ServerboundSaveCustomStratagemPacket::new
    );

    public static void handle(ServerPlayer player, ServerboundSaveCustomStratagemPacket payload) {
        if (!ModConfigs.canCustomize(player.getAbilities().instabuild)) {
            player.displayClientMessage(Component.translatable("message.cbc_stratagems.terminal.customize_denied"), true);
            return;
        }

        ActionResult result = StratagemCustomManager.saveCustom(
                player.getServer(),
                payload.definition().definition(),
                payload.disabled(),
                payload.overwrite()
        );
        PacketDistributor.sendToPlayer(player, new ClientboundStratagemSaveResultPacket(
                result.status() == ActionStatus.SUCCESS,
                result.id(),
                result.errors()
        ));
        if (result.status() == ActionStatus.SUCCESS) {
            player.displayClientMessage(Component.translatable("message.cbc_stratagems.terminal.saved", result.id().orElseThrow().toString()), true);
            StratagemCustomManager.refreshTerminal(player);
        } else if (result.status() == ActionStatus.NOT_CUSTOM) {
            player.displayClientMessage(Component.translatable("message.cbc_stratagems.terminal.not_custom"), true);
        }
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
