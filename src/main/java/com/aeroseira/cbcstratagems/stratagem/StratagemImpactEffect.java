package com.aeroseira.cbcstratagems.stratagem;

import com.mojang.serialization.Codec;
import java.util.Locale;
import net.minecraft.util.StringRepresentable;

public enum StratagemImpactEffect implements StringRepresentable {
    DEFAULT, SPARKS, NONE;

    public static final Codec<StratagemImpactEffect> CODEC = StringRepresentable.fromEnum(StratagemImpactEffect::values);

    @Override
    public String getSerializedName() {
        return name().toLowerCase(Locale.ROOT);
    }
}
