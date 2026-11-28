package com.aeroseira.cbcstratagems.registry;

import net.neoforged.fml.ModContainer;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.common.ModConfigSpec;

public final class ModConfigs {
    private static final ModConfigSpec.Builder BUILDER = new ModConfigSpec.Builder();

    public static final ModConfigSpec.BooleanValue CREATIVE_PLAYERS_ONLY_CAN_CUSTOMIZE;
    public static final ModConfigSpec.BooleanValue NO_COOLDOWN;
    public static final ModConfigSpec.DoubleValue COOLDOWN_MULTIPLIER;
    public static final ModConfigSpec SERVER_SPEC;

    static {
        BUILDER.push("terminal");
        CREATIVE_PLAYERS_ONLY_CAN_CUSTOMIZE = BUILDER
                .comment("When true, only creative mode players can create, edit, copy, disable, or delete stratagem definitions from the terminal.")
                .define("creativePlayersOnlyCanCustomize", true);
        BUILDER.pop();
        BUILDER.translation("cbc_stratagems.configuration.debug").push("debug");
        NO_COOLDOWN = BUILDER
                .translation("cbc_stratagems.configuration.noCooldown")
                .comment("Treat all stratagems as ready and skip recording cooldowns while enabled.")
                .define("noCooldown", false);
        BUILDER.pop();
        BUILDER.translation("cbc_stratagems.configuration.gameplay").push("gameplay");
        COOLDOWN_MULTIPLIER = BUILDER
                .translation("cbc_stratagems.configuration.cooldownMultiplier")
                .comment("Multiplier for newly applied cooldowns, rounded to the nearest tick.")
                .defineInRange("cooldownMultiplier", 1.0D, 0.0D, 10.0D);
        BUILDER.pop();
        SERVER_SPEC = BUILDER.build();
    }

    private ModConfigs() {
    }

    public static void register(ModContainer modContainer) {
        modContainer.registerConfig(ModConfig.Type.SERVER, SERVER_SPEC);
    }

    public static boolean canCustomize(boolean creativePlayer) {
        return !CREATIVE_PLAYERS_ONLY_CAN_CUSTOMIZE.get() || creativePlayer;
    }
}
