package com.aeroseira.cbcstratagems.item;

import com.aeroseira.cbcstratagems.registry.ModDataComponents;
import com.aeroseira.cbcstratagems.registry.ModItems;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;

public class StratagemLicenseItem extends Item {
    public StratagemLicenseItem(Properties properties) {
        super(properties);
    }

    public static ItemStack bound(ResourceLocation id, int count) {
        ItemStack stack = new ItemStack(ModItems.STRATAGEM_LICENSE.get(), count);
        stack.set(ModDataComponents.LICENSE_STRATAGEM, id);
        return stack;
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        ResourceLocation id = stack.get(ModDataComponents.LICENSE_STRATAGEM);
        if (id != null) {
            tooltip.add(Component.literal(id.toString()).withStyle(ChatFormatting.GRAY));
        }
    }
}
