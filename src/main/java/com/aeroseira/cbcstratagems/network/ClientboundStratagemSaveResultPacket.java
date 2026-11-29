package com.aeroseira.cbcstratagems.network;

import com.aeroseira.cbcstratagems.CBCStratagems;
import java.util.List;
import java.util.Optional;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * 服务端对 {@link ServerboundSaveCustomStratagemPacket} 的结果回执。
 * success=false 且 errors 非空时，errors 为校验/前缀冲突的具体原因，供编辑器逐条展示；
 * errors 为空时表示一般性失败（非自定义战备、IO 错误等），客户端显示通用失败提示。
 */
public record ClientboundStratagemSaveResultPacket(
        boolean success,
        Optional<ResourceLocation> id,
        List<Component> errors
) implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<ClientboundStratagemSaveResultPacket> TYPE =
            new CustomPacketPayload.Type<>(CBCStratagems.id("stratagem_save_result"));

    public static final StreamCodec<RegistryFriendlyByteBuf, ClientboundStratagemSaveResultPacket> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.BOOL,
            ClientboundStratagemSaveResultPacket::success,
            ByteBufCodecs.optional(ResourceLocation.STREAM_CODEC),
            ClientboundStratagemSaveResultPacket::id,
            ComponentSerialization.STREAM_CODEC.apply(ByteBufCodecs.list()),
            ClientboundStratagemSaveResultPacket::errors,
            ClientboundStratagemSaveResultPacket::new
    );

    public ClientboundStratagemSaveResultPacket {
        errors = List.copyOf(errors);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
