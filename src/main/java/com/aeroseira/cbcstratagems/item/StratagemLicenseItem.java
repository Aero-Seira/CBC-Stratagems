package com.aeroseira.cbcstratagems.item;

import com.aeroseira.cbcstratagems.registry.ModDataComponents;
import com.aeroseira.cbcstratagems.registry.ModItems;
import com.aeroseira.cbcstratagems.client.StratagemClientState;
import com.aeroseira.cbcstratagems.stratagem.StratagemCommand;
import com.aeroseira.cbcstratagems.stratagem.StratagemDefinition;
import com.aeroseira.cbcstratagems.stratagem.StratagemDefinitionSummary;
import com.aeroseira.cbcstratagems.stratagem.StratagemRegistry;
import java.util.List;
import java.util.Optional;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.fml.util.thread.EffectiveSide;

public class StratagemLicenseItem extends Item {
    public StratagemLicenseItem(Properties properties) {
        super(properties);
    }

    public static ItemStack bound(ResourceLocation id, int count) {
        ItemStack stack = new ItemStack(ModItems.STRATAGEM_LICENSE.get(), count);
        stack.set(ModDataComponents.LICENSE_STRATAGEM, id);
        return stack;
    }

    static Optional<StratagemDefinitionSummary> tooltipDefinition(ResourceLocation id) {
        if (FMLEnvironment.dist.isClient() && EffectiveSide.get().isClient()) {
            return StratagemClientState.get(id);
        }
        return StratagemRegistry.get(id).map(StratagemDefinition::summary);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        ResourceLocation id = stack.get(ModDataComponents.LICENSE_STRATAGEM);
        if (id != null) {
            tooltipDefinition(id).ifPresentOrElse(definition -> {
                tooltip.add(definition.name().copy().withStyle(ChatFormatting.GOLD));
                tooltip.add(Component.translatable("tooltip.cbc_stratagems.license.code", StratagemCommand.arrows(definition.command(), " ")));
                long ticks = definition.cooldownTicks();
                String seconds = ticks % 20 == 0 ? Long.toString(ticks / 20) : Double.toString(ticks / 20.0);
                tooltip.add(Component.translatable("tooltip.cbc_stratagems.license.cooldown", seconds).withStyle(ChatFormatting.GRAY));
            }, () -> tooltip.add(Component.translatable("message.cbc_stratagems.license.unknown_stratagem", id.toString()).withStyle(ChatFormatting.GRAY)));
        } else {
            tooltip.add(Component.translatable("message.cbc_stratagems.license.missing_stratagem").withStyle(ChatFormatting.GRAY));
        }
        tooltip.add(Component.translatable("tooltip.cbc_stratagems.license.unlock", Component.keybind("key.use")).withStyle(ChatFormatting.GRAY));
    }
}
