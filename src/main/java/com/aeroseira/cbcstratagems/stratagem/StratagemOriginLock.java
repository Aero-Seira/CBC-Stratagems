package com.aeroseira.cbcstratagems.stratagem;

import com.mojang.serialization.Codec;
import java.util.Locale;
import net.minecraft.util.StringRepresentable;

public enum StratagemOriginLock implements StringRepresentable {
    NONE, VOLLEY, STRIKE;

    public static final Codec<StratagemOriginLock> CODEC = StringRepresentable.fromEnum(StratagemOriginLock::values);

    @Override
    public String getSerializedName() {
        return name().toLowerCase(Locale.ROOT);
    }
}
