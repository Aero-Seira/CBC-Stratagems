package com.aeroseira.cbcstratagems.registry;

import com.aeroseira.cbcstratagems.CBCStratagems;
import com.aeroseira.cbcstratagems.client.StratagemClientState;
import com.aeroseira.cbcstratagems.compat.cbc.CbcStrikeShells;
import com.aeroseira.cbcstratagems.item.StratagemLicenseItem;
import com.aeroseira.cbcstratagems.stratagem.StratagemDefinition;
import com.aeroseira.cbcstratagems.stratagem.StratagemDefinitionSummary;
import com.aeroseira.cbcstratagems.stratagem.StratagemRegistry;
import java.util.stream.Stream;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.fml.util.thread.EffectiveSide;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class ModCreativeTabs {
    private static final DeferredRegister<CreativeModeTab> TABS = DeferredRegister.create(Registries.CREATIVE_MODE_TAB, CBCStratagems.MOD_ID);

    public static final DeferredHolder<CreativeModeTab, CreativeModeTab> CBC_STRATAGEMS = TABS.register(
            "cbc_stratagems",
            () -> CreativeModeTab.builder()
                    .title(Component.translatable("itemGroup.cbc_stratagems"))
                    .icon(() -> new ItemStack(ModItems.STRATAGEM_DEVICE.get()))
                    .displayItems((parameters, output) -> {
                        output.accept(ModItems.STRATAGEM_DEVICE.get());
                        output.accept(ModItems.STRATAGEM_LICENSE.get());
                        output.accept(ModItems.STRATAGEM_TERMINAL.get());
                        CbcStrikeShells.addCreativeItems(output);
                        licenseIds().sorted(ResourceLocation::compareNamespaced)
                                .forEach(id -> output.accept(StratagemLicenseItem.bound(id, 1)));
                    })
                    .build()
    );

    private ModCreativeTabs() {
    }

    private static Stream<ResourceLocation> licenseIds() {
        if (FMLEnvironment.dist.isClient() && EffectiveSide.get().isClient()) {
            return StratagemClientState.definitions().stream().map(StratagemDefinitionSummary::id);
        }
        return StratagemRegistry.definitions().stream().map(StratagemDefinition::id);
    }

    public static void register(IEventBus modEventBus) {
        TABS.register(modEventBus);
    }
}
