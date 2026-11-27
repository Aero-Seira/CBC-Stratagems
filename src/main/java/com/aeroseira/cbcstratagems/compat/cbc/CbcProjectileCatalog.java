package com.aeroseira.cbcstratagems.compat.cbc;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import rbasamoyai.createbigcannons.munitions.big_cannon.ProjectileBlock;
import rbasamoyai.createbigcannons.munitions.fuzes.FuzeItem;

/**
 * CBC 炮弹物品目录：注册表中所有 BlockItem 且其 Block 为 CBC ProjectileBlock 的物品，
 * 以及 CBC FuzeItem 引信物品。编辑器用它们提供可选列表；CBC 内部类引用集中在 compat/cbc。
 */
public final class CbcProjectileCatalog {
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
        return item instanceof BlockItem blockItem && blockItem.getBlock() instanceof ProjectileBlock<?>;
    }

    public static boolean isFuzeItem(Item item) {
        return item instanceof FuzeItem;
    }

    public static boolean isProjectileItem(ResourceLocation id) {
        return projectileItemIds().contains(id);
    }
}
