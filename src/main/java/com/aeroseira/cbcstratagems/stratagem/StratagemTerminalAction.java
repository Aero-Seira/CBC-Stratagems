package com.aeroseira.cbcstratagems.stratagem;

import com.mojang.serialization.Codec;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.util.StringRepresentable;

public enum StratagemTerminalAction implements StringRepresentable {
    CREATE("create"),
    EDIT("edit"),
    COPY("copy"),
    DISABLE("disable"),
    DELETE("delete");

    public static final Codec<StratagemTerminalAction> CODEC = StringRepresentable.fromEnum(StratagemTerminalAction::values);
    public static final StreamCodec<ByteBuf, StratagemTerminalAction> STREAM_CODEC = ByteBufCodecs.STRING_UTF8.map(
            StratagemTerminalAction::bySerializedName,
            StratagemTerminalAction::getSerializedName
    );

    private final String serializedName;

    StratagemTerminalAction(String serializedName) {
        this.serializedName = serializedName;
    }

    public static StratagemTerminalAction bySerializedName(String serializedName) {
        for (StratagemTerminalAction action : values()) {
            if (action.serializedName.equals(serializedName)) {
                return action;
            }
        }
        return CREATE;
    }

    @Override
    public String getSerializedName() {
        return serializedName;
    }
}
