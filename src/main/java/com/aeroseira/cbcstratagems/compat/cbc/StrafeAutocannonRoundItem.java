package com.aeroseira.cbcstratagems.compat.cbc;

import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.level.Level;
import rbasamoyai.createbigcannons.index.CBCDataComponents;
import rbasamoyai.createbigcannons.index.CBCMunitionPropertiesHandlers;
import rbasamoyai.createbigcannons.munitions.FuzedItemMunition;
import rbasamoyai.createbigcannons.munitions.autocannon.AutocannonRoundItem;
import rbasamoyai.createbigcannons.munitions.autocannon.config.AutocannonProjectilePropertiesComponent;

final class StrafeAutocannonRoundItem extends AutocannonRoundItem implements FuzedItemMunition {
    StrafeAutocannonRoundItem(Properties properties) {
        super(properties);
    }

    @Override
    public EntityType<StrafeAutocannonProjectile> getEntityType(ItemStack stack) {
        return CbcStrikeShells.STRAFE_ENTITY.get();
    }

    @Override
    public StrafeAutocannonProjectile getAutocannonProjectile(ItemStack stack, Level level) {
        var round = getEntityType(stack).create(level);
        round.setFuze(stack.getOrDefault(CBCDataComponents.FUZE, ItemContainerContents.EMPTY).copyOne());
        return round;
    }

    @Override
    public AutocannonProjectilePropertiesComponent getAutocannonProperties(ItemStack stack) {
        return CBCMunitionPropertiesHandlers.INERT_AUTOCANNON_PROJECTILE.getPropertiesOf(getEntityType(stack)).autocannonProperties();
    }
}
