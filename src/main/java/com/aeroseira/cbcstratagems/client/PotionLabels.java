package com.aeroseira.cbcstratagems.client;

import com.aeroseira.cbcstratagems.stratagem.StratagemProjectileStackSpec.FluidSpec;
import java.util.Optional;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.alchemy.Potion;

final class PotionLabels {
    private PotionLabels() {}

    static Component name(ResourceLocation id) {
        if (id == null) return Component.translatable("screen.cbc_stratagems.editor.select_none");
        return BuiltInRegistries.POTION.getHolder(id).map(holder -> Component.translatableWithFallback(
                Potion.getName(Optional.of(holder), "item.minecraft.potion.effect."), id.toString()))
                .orElseGet(() -> Component.literal(id.toString()));
    }

    static Component bottle(String type) {
        return Component.translatable("screen.cbc_stratagems.bottle_type." + (type == null ? FluidSpec.DEFAULT_BOTTLE_TYPE : type));
    }
}
