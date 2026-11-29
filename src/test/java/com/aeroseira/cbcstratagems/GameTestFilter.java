package com.aeroseira.cbcstratagems;

import java.util.Arrays;
import java.util.LinkedHashSet;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestRegistry;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;

@EventBusSubscriber(modid = CBCStratagems.MOD_ID)
public final class GameTestFilter {
    /** NeoForge 1.21.1 filters automatic discovery by template namespace only. Keep the original templates. */
    @SubscribeEvent
    public static void register(RegisterGameTestsEvent event) throws ClassNotFoundException {
        String filter = System.getProperty("cbcGameTestFilter");
        if (filter == null) return;
        var names = new LinkedHashSet<>(Arrays.asList(filter.split("\\s*,\\s*")));
        var scan = ModList.get().getModFileById(CBCStratagems.MOD_ID).getFile().getScanResult();
        for (var annotation : scan.getAnnotations()) {
            if (!annotation.annotationType().getClassName().equals(GameTestHolder.class.getName())) continue;
            var holder = Class.forName(annotation.clazz().getClassName(), false, GameTestFilter.class.getClassLoader());
            for (var method : holder.getDeclaredMethods()) {
                if (method.isAnnotationPresent(GameTest.class) && names.remove(method.getName()))
                    GameTestRegistry.register(method);
            }
        }
        if (!names.isEmpty()) throw new IllegalArgumentException("Unknown GameTest methods " + names);
    }
}
