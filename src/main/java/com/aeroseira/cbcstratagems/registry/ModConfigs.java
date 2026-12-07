package com.aeroseira.cbcstratagems.registry;

import net.neoforged.fml.ModContainer;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.common.ModConfigSpec;

public final class ModConfigs {
    private static final ModConfigSpec.Builder BUILDER = new ModConfigSpec.Builder();

    public static final ModConfigSpec.BooleanValue CREATIVE_PLAYERS_ONLY_CAN_CUSTOMIZE;
    public static final ModConfigSpec.BooleanValue NO_COOLDOWN;
    public static final ModConfigSpec.DoubleValue COOLDOWN_MULTIPLIER;
    public static final ModConfigSpec.BooleanValue CREATIVE_NO_COOLDOWN;
    public static final ModConfigSpec.BooleanValue CREATIVE_ALL_UNLOCKED;
    public static final ModConfigSpec.BooleanValue DESTRUCTION_ENABLED;
    public static final ModConfigSpec.BooleanValue ALTER_BLOCK_MATERIALS;
    public static final ModConfigSpec.DoubleValue SHIELD_RESISTANCE_THRESHOLD;
    public static final ModConfigSpec.BooleanValue ENTITY_DAMAGE_SHIELDING;
    public static final ModConfigSpec.DoubleValue DESTRUCTION_RADIUS_MULTIPLIER;
    public static final ModConfigSpec.DoubleValue DESTRUCTION_POWER_MULTIPLIER;
    public static final ModConfigSpec.DoubleValue DESTRUCTION_DROP_CHANCE;
    public static final ModConfigSpec.IntValue DESTRUCTION_MAX_BLOCKS_PER_TICK;
    public static final ModConfigSpec.IntValue WORKER_THREADS;
    public static final DamageCurve HEAVY_DAMAGE, SUPER_HEAVY_DAMAGE;
    public static final NuclearDamage FISSION_DAMAGE, FUSION_DAMAGE;
    public static final ModConfigSpec.DoubleValue EMP_DAMAGE;
    public record TacticalSettings(ModConfigSpec.DoubleValue radius, ModConfigSpec.DoubleValue damage,
            ModConfigSpec.BooleanValue breakBlocks, ModConfigSpec.DoubleValue resistanceCap) {}
    public static final TacticalSettings CLUSTER, AIRBURST, RAILCANNON;
    public static final ModConfigSpec.BooleanValue STRAFE_BREAK_BLOCKS;
    public static final ModConfigSpec.DoubleValue STRAFE_RADIUS, STRAFE_DAMAGE;
    public static final ModConfigSpec.IntValue BOMBLET_COUNT;
    public static final ModConfigSpec.DoubleValue BOMBLET_RADIUS, BURST_LIFT, SCAR_RADIUS, SHOCK_DAMAGE;
    public static final ModConfigSpec SERVER_SPEC;

    public record DamageCurve(ModConfigSpec.DoubleValue baseDamage, ModConfigSpec.DoubleValue falloffExponent,
            ModConfigSpec.DoubleValue coreBonus, ModConfigSpec.DoubleValue coreRadiusFraction,
            ModConfigSpec.DoubleValue coreExponent) {

        public double at(double distance, double range, double coreRadius) {
            double outer = Math.max(0, 1 - distance / range);
            double spike = Math.max(0, 1 - distance / (coreRadius * coreRadiusFraction.get()));
            return baseDamage.get() * Math.pow(outer, falloffExponent.get())
                    + coreBonus.get() * Math.pow(spike, coreExponent.get());
        }
    }

    public record NuclearDamage(DamageCurve flash, ModConfigSpec.DoubleValue machDamage,
            ModConfigSpec.DoubleValue machExponent, ModConfigSpec.DoubleValue sustainedDamage,
            ModConfigSpec.DoubleValue sustainedExponent) {}

    private static final String DAMAGE_KEY = "cbc_stratagems.configuration.damage.";

    private static ModConfigSpec.DoubleValue value(String name, double initial, double min, double max) {
        return BUILDER.translation(DAMAGE_KEY + name).defineInRange(name, initial, min, max);
    }

    private static DamageCurve curve(double base, double falloff, double bonus, double fraction, double exponent) {
        return new DamageCurve(value("baseDamage", base, 0, 1000000), value("falloffExponent", falloff, .1, 12),
                value("coreBonus", bonus, 0, 1000000), value("coreRadiusFraction", fraction, .01, 1),
                value("coreExponent", exponent, .1, 12));
    }

    private static NuclearDamage nuclear(double base, double bonus, double mach, double sustained) {
        BUILDER.translation(DAMAGE_KEY + "flash").push("flash");
        var flash = curve(base, 1, bonus, .20, 2.5);
        BUILDER.pop();
        return new NuclearDamage(flash, value("machDamage", mach, 0, 1000000),
                value("machExponent", 1, .1, 12), value("sustainedDamage", sustained, 0, 1000000),
                value("sustainedExponent", 1, .1, 12));
    }

    private static ModConfigSpec.Builder tacticalKey(String name, String description) {
        return BUILDER.translation("cbc_stratagems.configuration.tactical." + name).comment(description);
    }

    private static TacticalSettings tactical(String group, double radius, double damage, double cap) {
        BUILDER.translation("cbc_stratagems.configuration.tactical." + group).push(group);
        return new TacticalSettings(
                tacticalKey("radius", "Horizontal footprint or kinetic shock reach in blocks.").defineInRange("radius", radius, 1, 32),
                tacticalKey("damage", "Damage per exposed target in health points.").defineInRange("damage", damage, 0, 100000),
                tacticalKey("breakBlocks", "Allow this shell to remove eligible blocks.").define("breakBlocks", true),
                tacticalKey("resistanceCap", "Maximum resistance of eligible blocks.").defineInRange("resistanceCap", cap, 0, 100));
    }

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
        CREATIVE_NO_COOLDOWN = BUILDER
                .translation("cbc_stratagems.configuration.creativeNoCooldown")
                .comment("Treat all stratagems as ready and skip recording cooldowns for creative-mode players.")
                .define("creativeNoCooldown", true);
        CREATIVE_ALL_UNLOCKED = BUILDER
                .translation("cbc_stratagems.configuration.creativeAllUnlocked")
                .comment("Allow creative-mode players to use all active stratagems without unlocking them first.")
                .define("creativeAllUnlocked", true);
        COOLDOWN_MULTIPLIER = BUILDER
                .translation("cbc_stratagems.configuration.cooldownMultiplier")
                .comment("Multiplier for newly applied cooldowns, rounded to the nearest tick.")
                .defineInRange("cooldownMultiplier", 1.0D, 0.0D, 10.0D);
        BUILDER.pop();
        String radii = "Approximate destruction radii at default settings, in blocks.\n"
                + "380mm (HEAVY) single-stage core 11.385–13.455, no outer terrain wave.\n"
                + "500kg (SUPER_HEAVY) core 26.91–31.05, outer wave 33.6–38.8.\n"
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
        CLUSTER = tactical("cluster", 14, 48, 6);
        BOMBLET_COUNT = tacticalKey("bombletCount", "Bomblets in the five-tick burst window.").defineInRange("bombletCount", 22, 1, 48);
        BOMBLET_RADIUS = tacticalKey("bombletRadius", "Splash radius of each bomblet in blocks.").defineInRange("bombletRadius", 5.25, 1, 8);
        BUILDER.pop();
        AIRBURST = tactical("airburst", 18, 80, 6);
        BURST_LIFT = tacticalKey("burstLift", "Maximum clear-space lift on ground contact in blocks.").defineInRange("burstLift", 8.0, 1, 16);
        BUILDER.pop();
        RAILCANNON = tactical("railcannon", 4, 1600, 8);
        SCAR_RADIUS = tacticalKey("scarRadius", "Kinetic entry scar radius in blocks.").defineInRange("scarRadius", 1.5, .5, 2.5);
        SHOCK_DAMAGE = tacticalKey("shockDamage", "Off-axis shock damage in health points.").defineInRange("shockDamage", 80.0, 0, 100000);
        BUILDER.pop();
        BUILDER.translation("cbc_stratagems.configuration.damage").push("damage");
        BUILDER.translation(DAMAGE_KEY + "heavy").push("heavy");
        HEAVY_DAMAGE = curve(60, 2, 740, .50, 1.5);
        BUILDER.pop();
        BUILDER.translation(DAMAGE_KEY + "superHeavy").push("superHeavy");
        SUPER_HEAVY_DAMAGE = curve(240, 1.25, 1460, .55, 1.9);
        BUILDER.pop();
        BUILDER.translation(DAMAGE_KEY + "fission").push("fission");
        FISSION_DAMAGE = nuclear(220, 4800, 800, 1200);
        BUILDER.pop();
        BUILDER.translation(DAMAGE_KEY + "fusion").push("fusion");
        FUSION_DAMAGE = nuclear(360, 11640, 1600, 2400);
        EMP_DAMAGE = value("empDamage", 4, 0, 1000000);
        BUILDER.pop(3);
        BUILDER.translation("cbc_stratagems.configuration.tactical").push("tactical");
        tacticalKey("strafe", "Strafe autocannon blast.").push("strafe");
        STRAFE_BREAK_BLOCKS = tacticalKey("strafe.breakBlocks", "Break exposed fragile blocks softer and less blast-resistant than dirt.")
                .define("breakBlocks", true);
        STRAFE_RADIUS = tacticalKey("strafe.radius", "Blast radius in blocks.").defineInRange("radius", 5.0, .1, 32);
        STRAFE_DAMAGE = tacticalKey("strafe.damage", "Peak damage at the center in health points.").defineInRange("damage", 18.0, 0, 100000);
        BUILDER.pop(2);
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

    public static boolean hasNoCooldown(boolean creativePlayer) {
        return NO_COOLDOWN.get() || (creativePlayer && CREATIVE_NO_COOLDOWN.get());
    }

    public static boolean hasAllUnlocked(boolean creativePlayer) {
        return creativePlayer && CREATIVE_ALL_UNLOCKED.get();
    }

    public static boolean canCustomize(boolean creativePlayer) {
        return !CREATIVE_PLAYERS_ONLY_CAN_CUSTOMIZE.get() || creativePlayer;
    }
}
