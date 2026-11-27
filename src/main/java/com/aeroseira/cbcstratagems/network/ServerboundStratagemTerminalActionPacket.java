package com.aeroseira.cbcstratagems.network;

import com.aeroseira.cbcstratagems.CBCStratagems;
import com.aeroseira.cbcstratagems.registry.ModConfigs;
import com.aeroseira.cbcstratagems.stratagem.StratagemCustomManager;
import com.aeroseira.cbcstratagems.stratagem.StratagemCustomManager.ActionResult;
import com.aeroseira.cbcstratagems.stratagem.StratagemCustomManager.ActionStatus;
import com.aeroseira.cbcstratagems.stratagem.StratagemTerminalAction;
import java.util.Optional;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;

public record ServerboundStratagemTerminalActionPacket(
        StratagemTerminalAction action,
        Optional<ResourceLocation> stratagemId
) implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<ServerboundStratagemTerminalActionPacket> TYPE =
            new CustomPacketPayload.Type<>(CBCStratagems.id("stratagem_terminal_action"));

    public static final StreamCodec<RegistryFriendlyByteBuf, ServerboundStratagemTerminalActionPacket> STREAM_CODEC = StreamCodec.composite(
            StratagemTerminalAction.STREAM_CODEC,
            ServerboundStratagemTerminalActionPacket::action,
            ByteBufCodecs.optional(ResourceLocation.STREAM_CODEC),
            ServerboundStratagemTerminalActionPacket::stratagemId,
            ServerboundStratagemTerminalActionPacket::new
    );

    public static void handle(ServerPlayer player, ServerboundStratagemTerminalActionPacket payload) {
        if (!ModConfigs.canCustomize(player.getAbilities().instabuild)) {
            player.displayClientMessage(Component.translatable("message.cbc_stratagems.terminal.customize_denied"), true);
            return;
        }

        Optional<ResourceLocation> id = payload.stratagemId();
        if (payload.action() != StratagemTerminalAction.CREATE) {
            if (id.isEmpty() || StratagemCustomManager.getKnownDefinition(id.get()).isEmpty()) {
                player.displayClientMessage(Component.translatable("message.cbc_stratagems.terminal.unknown_stratagem"), true);
                return;
            }
        }

        ActionResult result = switch (payload.action()) {
            case CREATE, EDIT -> {
                player.displayClientMessage(Component.translatable(
                        "message.cbc_stratagems.terminal.action_reserved",
                        payload.action().getSerializedName()
                ), true);
                yield null;
            }
            case COPY -> StratagemCustomManager.copyAsCustom(player.getServer(), id.orElseThrow());
            case DISABLE -> StratagemCustomManager.setDisabled(
                    player.getServer(),
                    id.orElseThrow(),
                    !StratagemCustomManager.isDisabled(id.orElseThrow())
            );
            case DELETE -> StratagemCustomManager.deleteCustom(player.getServer(), id.orElseThrow());
        };

        if (result != null) {
            displayResult(player, payload.action(), result);
            StratagemCustomManager.refreshTerminal(player);
        }
    }

    private static void displayResult(ServerPlayer player, StratagemTerminalAction action, ActionResult result) {
        if (result.status() == ActionStatus.UNKNOWN) {
            player.displayClientMessage(Component.translatable("message.cbc_stratagems.terminal.unknown_stratagem"), true);
            return;
        }
        if (result.status() == ActionStatus.NOT_CUSTOM) {
            player.displayClientMessage(Component.translatable("message.cbc_stratagems.terminal.not_custom"), true);
            return;
        }
        if (result.status() == ActionStatus.FAILED) {
            if (result.errors().isEmpty()) {
                player.displayClientMessage(Component.translatable("message.cbc_stratagems.terminal.action_failed"), true);
            } else {
                player.displayClientMessage(Component.literal(result.errors().getFirst()), true);
            }
            return;
        }

        Component message = switch (action) {
            case COPY -> Component.translatable("message.cbc_stratagems.terminal.copied", result.id().orElseThrow().toString());
            case DISABLE -> StratagemCustomManager.isDisabled(result.id().orElseThrow())
                    ? Component.translatable("message.cbc_stratagems.terminal.disabled", result.id().orElseThrow().toString())
                    : Component.translatable("message.cbc_stratagems.terminal.enabled", result.id().orElseThrow().toString());
            case DELETE -> Component.translatable("message.cbc_stratagems.terminal.deleted", result.id().orElseThrow().toString());
            case CREATE, EDIT -> Component.empty();
        };
        if (!message.getString().isEmpty()) {
            player.displayClientMessage(message, true);
        }
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
