package com.aeroseira.cbcstratagems.compat.cbc;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.material.Fluids;
import rbasamoyai.createbigcannons.index.CBCItems;
import rbasamoyai.createbigcannons.munitions.autocannon.AutocannonAmmoItem;
import rbasamoyai.createbigcannons.munitions.autocannon.AutocannonRoundItem;
import rbasamoyai.createbigcannons.munitions.big_cannon.ProjectileBlock;
import rbasamoyai.createbigcannons.munitions.big_cannon.fluid_shell.AbstractFluidShellBlockEntity;
import rbasamoyai.createbigcannons.munitions.fuzes.FuzeItem;

/**
 * Registry-backed choices for projectile IDs (including loose rounds) and fuzes.
 */
public final class CbcProjectileCatalog {
    public static final ResourceLocation FLUID_SHELL = ResourceLocation.parse("createbigcannons:fluid_shell");
    private static final ResourceLocation POTION = ResourceLocation.parse("create:potion");
    private static final ResourceLocation FLOWING_POTION = ResourceLocation.parse("create:flowing_potion");
    private static volatile List<ResourceLocation> cached;
    private static volatile List<ResourceLocation> cachedFuzes;

    private CbcProjectileCatalog() {
    }

    public static List<ResourceLocation> projectileItemIds() {
        List<ResourceLocation> result = cached;
        if (result == null) {
            List<ResourceLocation> ids = new ArrayList<>();
            for (Item item : BuiltInRegistries.ITEM) {
                if (isProjectileItem(item)) {
                    ids.add(BuiltInRegistries.ITEM.getKey(item));
                }
            }
            ids.sort(ResourceLocation::compareNamespaced);
            result = List.copyOf(ids);
            cached = result;
        }
        return result;
    }

    public static List<ResourceLocation> fuzeItemIds() {
        List<ResourceLocation> result = cachedFuzes;
        if (result == null) {
            List<ResourceLocation> ids = new ArrayList<>();
            for (Item item : BuiltInRegistries.ITEM) {
                if (isFuzeItem(item)) {
                    ids.add(BuiltInRegistries.ITEM.getKey(item));
                }
            }
            ids.sort(ResourceLocation::compareNamespaced);
            result = List.copyOf(ids);
            cachedFuzes = result;
        }
        return result;
    }

    public static boolean isProjectileItem(Item item) {
        // An ID-only spec starts with the item's default stack. A bare cartridge has no entity type.
        if (item instanceof AutocannonAmmoItem ammo) return ammo.getEntityType(item.getDefaultInstance()) != null;
        if (item instanceof AutocannonRoundItem round) return round.getEntityType(item.getDefaultInstance()) != null;
        return item instanceof BlockItem blockItem && blockItem.getBlock() instanceof ProjectileBlock<?>;
    }

    public static boolean isPotionFluid(ResourceLocation id) {
        return POTION.equals(id) || FLOWING_POTION.equals(id);
    }

    public static List<ResourceLocation> fluidIds() {
        return BuiltInRegistries.FLUID.stream()
                .filter(fluid -> fluid != Fluids.EMPTY && fluid.defaultFluidState().isSource())
                .map(BuiltInRegistries.FLUID::getKey).sorted(ResourceLocation::compareNamespaced).toList();
    }

    public static List<ResourceLocation> potionIds() {
        return BuiltInRegistries.POTION.keySet().stream().sorted(ResourceLocation::compareNamespaced).toList();
    }

    public static int fluidShellCapacity() {
        return AbstractFluidShellBlockEntity.getFluidShellCapacity();
    }

    public static List<ResourceLocation> tracerItemIds() {
        return List.of(CBCItems.TRACER_TIP.getId());
    }

    public static boolean isTracerItem(Item item) {
        return item == CBCItems.TRACER_TIP.get();
    }

    public static boolean isFuzeItem(Item item) {
        return item instanceof FuzeItem;
    }

    public static boolean isProjectileItem(ResourceLocation id) {
        return projectileItemIds().contains(id);
    }
}
