package com.aeroseira.cbcstratagems.stratagem;

import com.mojang.serialization.Codec;
import java.util.Locale;
import net.minecraft.util.StringRepresentable;

public enum StratagemMotionMode implements StringRepresentable {
    BALLISTIC, GLIDE;

    public static final Codec<StratagemMotionMode> CODEC = StringRepresentable.fromEnum(StratagemMotionMode::values);

    @Override
    public String getSerializedName() {
        return name().toLowerCase(Locale.ROOT);
    }
}
