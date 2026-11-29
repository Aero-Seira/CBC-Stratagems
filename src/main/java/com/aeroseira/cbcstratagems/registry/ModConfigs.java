package com.aeroseira.cbcstratagems.registry;

import net.neoforged.fml.ModContainer;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.common.ModConfigSpec;

public final class ModConfigs {
    private static final ModConfigSpec.Builder BUILDER = new ModConfigSpec.Builder();

    public static final ModConfigSpec.BooleanValue CREATIVE_PLAYERS_ONLY_CAN_CUSTOMIZE;
    public static final ModConfigSpec.BooleanValue NO_COOLDOWN;
    public static final ModConfigSpec.DoubleValue COOLDOWN_MULTIPLIER;
    public static final ModConfigSpec.BooleanValue DESTRUCTION_ENABLED;
    public static final ModConfigSpec.BooleanValue ALTER_BLOCK_MATERIALS;
    public static final ModConfigSpec.DoubleValue SHIELD_RESISTANCE_THRESHOLD;
    public static final ModConfigSpec.BooleanValue ENTITY_DAMAGE_SHIELDING;
    public static final ModConfigSpec.DoubleValue DESTRUCTION_RADIUS_MULTIPLIER;
    public static final ModConfigSpec.DoubleValue DESTRUCTION_POWER_MULTIPLIER;
    public static final ModConfigSpec.DoubleValue DESTRUCTION_DROP_CHANCE;
    public static final ModConfigSpec.IntValue DESTRUCTION_MAX_BLOCKS_PER_TICK;
    public static final ModConfigSpec.IntValue WORKER_THREADS;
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
        String radii = "Approximate destruction radii at default settings, in blocks.\n"
                + "380mm (HEAVY) single-stage core 11–13, no outer terrain wave.\n"
                + "500kg (SUPER_HEAVY) core 26–30, outer wave 52–60.\n"
                + "FISSION core 56, terrain cut ends at 95, structural falloff 95–146, bare trunks 146–180.\n"
                + "FUSION core 76, terrain cut ends at 119, structural falloff 119–195, bare trunks 195–245.\n"
                + "Across the inner 60% of the outer band, stone bricks, planks and logs progressively survive. "
                + "The outer 40% retains trunks and clears exposed leaves, vegetation and glass.";
        BUILDER.translation("cbc_stratagems.configuration.destruction").push("destruction");
        DESTRUCTION_ENABLED = BUILDER.translation("cbc_stratagems.configuration.enabled")
                .comment("Enable custom strike destruction for supported shells.").define("enabled", true);
        ALTER_BLOCK_MATERIALS = BUILDER.translation("cbc_stratagems.configuration.alterBlockMaterials")
                .comment("Allow nuclear heat to change exposed geological blocks into scorched or vitrified materials.")
                .define("alterBlockMaterials", false);
        SHIELD_RESISTANCE_THRESHOLD = BUILDER.translation("cbc_stratagems.configuration.shieldResistanceThreshold")
                .comment("Minimum explosion resistance for a hard terrain shield. Unbreakable blocks always shield. Set to 1200 for obsidian.")
                .defineInRange("shieldResistanceThreshold", 3600000.0D, 100.0D, 1.0E9D);
        ENTITY_DAMAGE_SHIELDING = BUILDER.translation("cbc_stratagems.configuration.entityDamageShielding")
                .comment("Apply cover to entity damage and knockback from conventional blasts, nuclear flash and blast waves.")
                .define("entityDamageShielding", false);
        DESTRUCTION_RADIUS_MULTIPLIER = BUILDER.translation("cbc_stratagems.configuration.radiusMultiplier")
                .comment("Scale crater dimensions and wave reach.", radii)
                .defineInRange("radiusMultiplier", 1.0D, 0.25D, 2.0D);
        DESTRUCTION_POWER_MULTIPLIER = BUILDER.translation("cbc_stratagems.configuration.powerMultiplier")
                .comment("Scale excavation energy, nuclear cut depth and penetration, entity damage and knockback. Wave radii stay fixed.", radii)
                .defineInRange("powerMultiplier", 1.0D, 0.25D, 4.0D);
        DESTRUCTION_DROP_CHANCE = BUILDER.translation("cbc_stratagems.configuration.dropChance")
                .comment("Base probability of rolling conventional block loot, before preset scaling.")
                .defineInRange("dropChance", 0.05D, 0.0D, 1.0D);
        WORKER_THREADS = BUILDER.translation("cbc_stratagems.configuration.workerThreads")
                .comment("Crater planning workers. 0 uses half the CPU cores (2–4), 1 runs on the server thread, 2–8 selects a fixed pool.")
                .defineInRange("workerThreads", 0, 0, 8);
        DESTRUCTION_MAX_BLOCKS_PER_TICK = BUILDER.translation("cbc_stratagems.configuration.maxBlocksPerTick")
                .comment("Shared per-server block budget for nuclear excavation and scheduled blast waves.")
                .defineInRange("maxBlocksPerTick", 180000, 250, 250000);
        BUILDER.pop();
        SERVER_SPEC = BUILDER.build();
    }

    private ModConfigs() {
    }

    public static void register(ModContainer modContainer) {
        modContainer.registerConfig(ModConfig.Type.SERVER, SERVER_SPEC);
    }

    public static boolean destructionEnabled() { return DESTRUCTION_ENABLED.get(); }
    public static double destructionRadiusMultiplier() { return DESTRUCTION_RADIUS_MULTIPLIER.get(); }
    public static double destructionPowerMultiplier() { return DESTRUCTION_POWER_MULTIPLIER.get(); }
    public static double destructionDropChance() { return DESTRUCTION_DROP_CHANCE.get(); }
    public static int destructionMaxBlocksPerTick() { return DESTRUCTION_MAX_BLOCKS_PER_TICK.get(); }

    public static boolean canCustomize(boolean creativePlayer) {
        return !CREATIVE_PLAYERS_ONLY_CAN_CUSTOMIZE.get() || creativePlayer;
    }
}
