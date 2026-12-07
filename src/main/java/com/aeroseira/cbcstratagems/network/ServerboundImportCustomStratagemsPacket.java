package com.aeroseira.cbcstratagems.network;

import com.aeroseira.cbcstratagems.CBCStratagems;
import com.aeroseira.cbcstratagems.registry.ModConfigs;
import com.aeroseira.cbcstratagems.stratagem.StratagemCustomManager;
import com.aeroseira.cbcstratagems.stratagem.StratagemCustomManager.ImportRequest;
import java.util.List;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;

public record ServerboundImportCustomStratagemsPacket(List<ServerboundSaveCustomStratagemPacket> items) implements CustomPacketPayload {
    public static final int MAX_ITEMS = 64;
    public static final Type<ServerboundImportCustomStratagemsPacket> TYPE = new Type<>(CBCStratagems.id("import_custom_stratagems"));
    public static final StreamCodec<RegistryFriendlyByteBuf, ServerboundImportCustomStratagemsPacket> STREAM_CODEC =
            ServerboundSaveCustomStratagemPacket.STREAM_CODEC.apply(ByteBufCodecs.list(MAX_ITEMS))
                    .map(ServerboundImportCustomStratagemsPacket::new, ServerboundImportCustomStratagemsPacket::items);

    public static void handle(ServerPlayer player, ServerboundImportCustomStratagemsPacket payload) {
        if (!ModConfigs.canCustomize(player.getAbilities().instabuild)) {
            var message = Component.translatable("message.cbc_stratagems.terminal.customize_denied");
            PacketDistributor.sendToPlayer(player, new ClientboundStratagemImportResultPacket(0, payload.items.size(), List.of(), List.of(message)));
            player.displayClientMessage(message, true);
            return;
        }
        var requests = payload.items.stream().map(item -> new ImportRequest(item.definition().definition(), item.disabled(), item.overwrite())).toList();
        var result = StratagemCustomManager.importCustomBatch(player.getServer(), requests);
        // Refresh the cache before delivering the result that may transition the import screen.
        if (result.importedCount() > 0) StratagemCustomManager.refreshTerminal(player);
        var errors = result.failures().stream().<Component>map(failure -> Component.translatable(
                "message.cbc_stratagems.import.item_error", failure.id().toString(), failure.errors().getFirst())).toList();
        var reply = new ClientboundStratagemImportResultPacket(result.importedCount(), result.failedCount(), result.importedIds(), errors);
        PacketDistributor.sendToPlayer(player, reply);
        player.displayClientMessage(reply.summary(), true);
    }

    @Override
    public Type<ServerboundImportCustomStratagemsPacket> type() { return TYPE; }
}
