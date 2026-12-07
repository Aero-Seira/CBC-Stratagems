package com.aeroseira.cbcstratagems.stratagem;

import com.aeroseira.cbcstratagems.compat.cbc.CbcProjectileCatalog;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.material.Fluids;

public final class StratagemValidator {
    private static final int MAX_COOLDOWN_TICKS = 72000;
    private static final int MAX_COUNTDOWN_TICKS = 72000;
    private static final int MAX_COMMAND_LENGTH = 16;
    private static final int MAX_VOLLEYS = 64;
    private static final int MAX_TOTAL_SHOTS = 1024;
    private static final int MAX_PLAN_DURATION_TICKS = 72000;
    private static final int MAX_SHOTS = 256;
    private static final int MAX_INTERVAL_TICKS = 6000;
    private static final int MAX_START_TICKS = 6000;
    private static final int MAX_REPEAT = 64;
    private static final int MAX_SPAWN_HEIGHT = 512;
    private static final double MAX_HORIZONTAL_DISTANCE = 512.0D;
    private static final int MAX_BEARING_STEPS = 64;
    private static final int MAX_RADIUS_STEPS = 16;
    private static final float MAX_POWER = 128.0F;
    public static final float MAX_BALLISTIC_OVERRIDE = 128.0F;
    private static final float MAX_SPREAD = 32.0F;
    private static final int MAX_OBSTRUCTION_BLOCKS = 512;
    public static final double MAX_TARGETING_SPEED = 512.0D;
    private static final double MAX_TARGETING_RADIUS = 512.0D;

    private StratagemValidator() {
    }

    public static List<String> validateDefinition(StratagemDefinition definition) {
        return validateDefinitionMessages(definition).stream().map(Component::getString).toList();
    }

    private static final class ValidationErrors {
        private final List<Component> messages = new ArrayList<>();

        void add(String text) {
            messages.add(Component.literal(text));
        }
    }

    public static List<Component> validateDefinitionMessages(StratagemDefinition definition) {
        ValidationErrors errors = new ValidationErrors();

        if (definition.command().isEmpty()) {
            errors.add("command must not be empty");
        } else if (definition.command().size() > MAX_COMMAND_LENGTH) {
            errors.add("command must not exceed " + MAX_COMMAND_LENGTH + " inputs");
        }
        if (definition.cooldownTicks() < 0) {
            errors.add("cooldown_ticks must be >= 0");
        } else if (definition.cooldownTicks() > MAX_COOLDOWN_TICKS) {
            errors.add("cooldown_ticks must be <= " + MAX_COOLDOWN_TICKS);
        }
        if (definition.countdownTicks() < 0) {
            errors.add("countdown_ticks must be >= 0");
        } else if (definition.countdownTicks() > MAX_COUNTDOWN_TICKS) {
            errors.add("countdown_ticks must be <= " + MAX_COUNTDOWN_TICKS);
        }

        StratagemFirePlan firePlan = definition.firePlan();
        if (firePlan.volleys().isEmpty()) {
            errors.add("fire_plan.volleys must not be empty");
        } else if (firePlan.volleys().size() > MAX_VOLLEYS) {
            errors.add("fire_plan.volleys must not exceed " + MAX_VOLLEYS);
        }
        int totalShots = StratagemFireSchedule.totalShots(firePlan);
        if (totalShots > MAX_TOTAL_SHOTS) {
            errors.add("fire_plan must not schedule more than " + MAX_TOTAL_SHOTS + " shots in total");
        }
        int totalDuration = StratagemFireSchedule.totalDurationTicks(firePlan);
        if (totalDuration > MAX_PLAN_DURATION_TICKS) {
            errors.add("fire_plan must not span more than " + MAX_PLAN_DURATION_TICKS + " ticks in total");
        }

        for (int i = 0; i < firePlan.volleys().size(); i++) {
            validateFireEntry("fire_plan.volleys[" + i + "]", firePlan.volleys().get(i), errors);
        }

        return errors.messages;
    }

    public static List<String> validateNoPrefixConflicts(Collection<StratagemDefinition> definitions) {
        List<String> errors = new ArrayList<>();
        for (List<String> definitionErrors : validatePrefixConflictsByDefinition(definitions).values()) {
            errors.addAll(definitionErrors);
        }
        return errors;
    }

    public static Map<ResourceLocation, List<String>> validatePrefixConflictsByDefinition(Collection<StratagemDefinition> definitions) {
        Map<ResourceLocation, List<String>> errorsByDefinition = new LinkedHashMap<>();
        List<StratagemDefinition> ordered = List.copyOf(definitions);

        for (int i = 0; i < ordered.size(); i++) {
            for (int j = i + 1; j < ordered.size(); j++) {
                StratagemDefinition left = ordered.get(i);
                StratagemDefinition right = ordered.get(j);
                if (isPrefix(left.command(), right.command())) {
                    addConflict(errorsByDefinition, left.id(), left.id() + " command is a prefix of " + right.id());
                    addConflict(errorsByDefinition, right.id(), left.id() + " command is a prefix of " + right.id());
                } else if (isPrefix(right.command(), left.command())) {
                    addConflict(errorsByDefinition, left.id(), right.id() + " command is a prefix of " + left.id());
                    addConflict(errorsByDefinition, right.id(), right.id() + " command is a prefix of " + left.id());
                }
            }
        }

        return errorsByDefinition;
    }

    private static void addConflict(Map<ResourceLocation, List<String>> errorsByDefinition, ResourceLocation id, String message) {
        errorsByDefinition.computeIfAbsent(id, ignored -> new ArrayList<>()).add(message);
    }

    private static void validateFireEntry(String path, StratagemFireEntry entry, ValidationErrors errors) {
        validateProjectileStack(path + ".projectile_stack", entry.projectileStack(), errors);

        if (entry.startTicks() < 0) {
            errors.add(path + ".start_ticks must be >= 0");
        } else if (entry.startTicks() > MAX_START_TICKS) {
            errors.add(path + ".start_ticks must be <= " + MAX_START_TICKS);
        }
        if (entry.shots() < 1) {
            errors.add(path + ".shots must be >= 1");
        } else if (entry.shots() > MAX_SHOTS) {
            errors.add(path + ".shots must be <= " + MAX_SHOTS);
        }
        if (!Double.isFinite(entry.shotIntervalTicks()) || entry.shotIntervalTicks() < 0 || entry.shotIntervalTicks() > MAX_INTERVAL_TICKS) {
            errors.messages.add(Component.translatable("validation.cbc_stratagems.shot_interval", path + ".shot_interval_ticks", MAX_INTERVAL_TICKS));
        }
        if (entry.repeat() < 1) {
            errors.add(path + ".repeat must be >= 1");
        } else if (entry.repeat() > MAX_REPEAT) {
            errors.add(path + ".repeat must be <= " + MAX_REPEAT);
        }
        if (entry.repeatIntervalTicks() < 0) {
            errors.add(path + ".repeat_interval_ticks must be >= 0");
        } else if (entry.repeatIntervalTicks() > MAX_INTERVAL_TICKS) {
            errors.add(path + ".repeat_interval_ticks must be <= " + MAX_INTERVAL_TICKS);
        }

        validateTargeting(path + ".targeting", entry.targeting(), errors);
        validateTrajectory(path + ".trajectory", entry.trajectory(), errors);
        validateLaunch(path + ".launch", entry.launch(), errors);
    }

    private static void validateProjectileStack(String path, StratagemProjectileStackSpec spec, ValidationErrors errors) {
        if (spec.count() < 1) {
            errors.add(path + ".count must be >= 1");
        }

        BuiltInRegistries.ITEM.getOptional(spec.id()).ifPresentOrElse(item -> {
            validateProjectileItem(path + ".id", spec.id().toString(), item, errors);
            if (spec.count() > item.getDefaultMaxStackSize()) {
                errors.add(path + ".count must be <= " + item.getDefaultMaxStackSize() + " for item " + spec.id());
            }
        }, () -> errors.add(path + ".id is not a registered item: " + spec.id()));

        spec.fuze().ifPresent(fuze -> BuiltInRegistries.ITEM.getOptional(fuze.id()).ifPresentOrElse(item -> {
            if (!CbcProjectileCatalog.isFuzeItem(item)) {
                errors.add(path + ".fuze.id is not a CBC fuze item: " + fuze.id());
            }
            fuze.timerTicks().ifPresent(timerTicks -> {
                if (timerTicks < 0) {
                    errors.add(path + ".fuze.timer_ticks must be >= 0");
                }
            });
            fuze.detonationDistance().ifPresent(distance -> {
                if (distance < 1) {
                    errors.add(path + ".fuze.detonation_distance must be >= 1");
                }
            });
        }, () -> errors.add(path + ".fuze.id is not a registered item: " + fuze.id())));

        spec.tracer().ifPresent(tracer -> {
            if (BuiltInRegistries.ITEM.getOptional(tracer.id()).filter(CbcProjectileCatalog::isTracerItem).isEmpty()) {
                errors.messages.add(Component.translatable("validation.cbc_stratagems.tracer", path + ".tracer.id", tracer.id().toString()));
            }
        });

        spec.fluid().ifPresent(fluid -> {
            int capacity = CbcProjectileCatalog.FLUID_SHELL.equals(spec.id())
                    ? CbcProjectileCatalog.fluidShellCapacity() : Integer.MAX_VALUE;
            if (fluid.amount() < 1 || fluid.amount() > capacity) {
                errors.messages.add(Component.translatable("validation.cbc_stratagems.fluid_amount", path + ".fluid.amount", capacity));
            }
            validatePotionSettings(path + ".fluid", fluid, errors.messages);
            BuiltInRegistries.FLUID.getOptional(fluid.id()).ifPresentOrElse(registeredFluid -> {
                if (registeredFluid == Fluids.EMPTY) {
                    errors.add(path + ".fluid.id must not be minecraft:empty");
                }
            }, () -> errors.add(path + ".fluid.id is not a registered fluid: " + fluid.id()));
        });
    }

    static void validatePotionSettings(String path, StratagemProjectileStackSpec.FluidSpec fluid, List<Component> errors) {
        if ((fluid.potion().isPresent() || fluid.bottleType().isPresent()) && !CbcProjectileCatalog.isPotionFluid(fluid.id())) {
            errors.add(Component.translatable("validation.cbc_stratagems.potion_fluid", path, fluid.id().toString()));
        }
        fluid.potion().filter(id -> !BuiltInRegistries.POTION.containsKey(id)).ifPresent(id ->
                errors.add(Component.translatable("validation.cbc_stratagems.unknown_potion", path + ".potion", id.toString())));
        fluid.bottleType().filter(type -> !StratagemProjectileStackSpec.FluidSpec.BOTTLE_TYPES.contains(type)).ifPresent(type ->
                errors.add(Component.translatable("validation.cbc_stratagems.bottle_type", path + ".bottle_type", type)));
    }

    private static void validateProjectileItem(String path, String encodedId, Item item, ValidationErrors errors) {
        if (item == Items.AIR) {
            errors.add(path + " must not be minecraft:air");
            return;
        }
        if (!CbcProjectileCatalog.isProjectileItem(item)) {
            errors.add(path + " is not a supported CBC projectile item: " + encodedId);
        }
    }

    private static void validateTargeting(String path, StratagemTargetingSpec targeting, ValidationErrors errors) {
        if (!Double.isFinite(targeting.pathSpeed()) || targeting.pathSpeed() < 0.0D || targeting.pathSpeed() > MAX_TARGETING_SPEED) {
            errors.add(path + ".path_speed must be finite and between 0 and " + MAX_TARGETING_SPEED);
        }
        if (targeting.radius() < 0.0D) {
            errors.add(path + ".radius must be >= 0");
        } else if (targeting.radius() > MAX_TARGETING_RADIUS) {
            errors.add(path + ".radius must be <= " + MAX_TARGETING_RADIUS);
        }
        if (targeting.lockRadius() < 0.0D) {
            errors.add(path + ".lock_radius must be >= 0");
        } else if (targeting.lockRadius() > MAX_TARGETING_RADIUS) {
            errors.add(path + ".lock_radius must be <= " + MAX_TARGETING_RADIUS);
        }
        if (targeting.type() == StratagemTargetingType.AUTO_LOCK && targeting.lockRadius() <= 0.0D) {
            errors.add(path + ".lock_radius must be > 0 for auto_lock targeting");
        }
        validateOffset(path + ".start_offset_x", targeting.startOffsetX(), errors);
        validateOffset(path + ".start_offset_z", targeting.startOffsetZ(), errors);
        validateOffset(path + ".end_offset_x", targeting.endOffsetX(), errors);
        validateOffset(path + ".end_offset_z", targeting.endOffsetZ(), errors);
    }

    private static void validateOffset(String path, double offset, ValidationErrors errors) {
        if (!Double.isFinite(offset) || Math.abs(offset) > MAX_TARGETING_RADIUS) {
            errors.add(path + " must be a finite number within +/-" + MAX_TARGETING_RADIUS);
        }
    }

    private static void validateTrajectory(String path, StratagemTrajectorySpec trajectory, ValidationErrors errors) {
        if (trajectory.maxObstructionBlocks() < 0) {
            errors.add(path + ".max_obstruction_blocks must be >= 0");
        } else if (trajectory.maxObstructionBlocks() > MAX_OBSTRUCTION_BLOCKS) {
            errors.add(path + ".max_obstruction_blocks must be <= " + MAX_OBSTRUCTION_BLOCKS);
        }
        if (trajectory.spawnDistance() < 0.0D) {
            errors.add(path + ".spawn_distance must be >= 0");
        } else if (trajectory.spawnDistance() > MAX_HORIZONTAL_DISTANCE) {
            errors.add(path + ".spawn_distance must be <= " + MAX_HORIZONTAL_DISTANCE);
        }
        if (trajectory.searchRadius() < 0.0D) {
            errors.add(path + ".search_radius must be >= 0");
        } else if (trajectory.searchRadius() > MAX_HORIZONTAL_DISTANCE) {
            errors.add(path + ".search_radius must be <= " + MAX_HORIZONTAL_DISTANCE);
        }
        if (trajectory.minElevationDegrees() <= 0.0D || trajectory.minElevationDegrees() >= 90.0D) {
            errors.add(path + ".min_elevation_degrees must be > 0 and < 90");
        }
        if (trajectory.bearingSteps() < 1) {
            errors.add(path + ".bearing_steps must be >= 1");
        } else if (trajectory.bearingSteps() > MAX_BEARING_STEPS) {
            errors.add(path + ".bearing_steps must be <= " + MAX_BEARING_STEPS);
        }
        if (trajectory.radiusSteps() < 1) {
            errors.add(path + ".radius_steps must be >= 1");
        } else if (trajectory.radiusSteps() > MAX_RADIUS_STEPS) {
            errors.add(path + ".radius_steps must be <= " + MAX_RADIUS_STEPS);
        }
    }

    private static void validateLaunch(String path, StratagemLaunchSpec launch, ValidationErrors errors) {
        launch.durabilityMass().ifPresent(value -> validateBallisticOverride(path + ".durability_mass", value, errors));
        launch.penetration().ifPresent(value -> validateBallisticOverride(path + ".penetration", value, errors));
        launch.toughness().ifPresent(value -> validateBallisticOverride(path + ".toughness", value, errors));
        if (!validSoundOffset(launch.fireSoundOffsetTicks()))
            errors.messages.add(Component.translatable("validation.cbc_stratagems.sound_offset", path + ".fire_sound_offset_ticks"));
        if (launch.incomingSoundOffsetTicks().filter(offset -> !validSoundOffset(offset)).isPresent())
            errors.messages.add(Component.translatable("validation.cbc_stratagems.sound_offset", path + ".incoming_sound_offset_ticks"));
        if (launch.fireSound().isPresent() && !validSoundId(launch.fireSound().get())) {
            errors.messages.add(Component.translatable("validation.cbc_stratagems.fire_sound", path + ".fire_sound"));
        }
        if (launch.incomingSound().isPresent() && !validSoundId(launch.incomingSound().get())) {
            errors.messages.add(Component.translatable("validation.cbc_stratagems.fire_sound", path + ".incoming_sound"));
        }
        if (launch.impactSound().isPresent() && !validSoundId(launch.impactSound().get())) {
            errors.messages.add(Component.translatable("validation.cbc_stratagems.fire_sound", path + ".impact_sound"));
        }
        if (launch.explosionSound().isPresent() && !validSoundId(launch.explosionSound().get())) {
            errors.messages.add(Component.translatable("validation.cbc_stratagems.fire_sound", path + ".explosion_sound"));
        }
        if (launch.spawnHeight() <= 0) {
            errors.add(path + ".spawn_height must be > 0");
        } else if (launch.spawnHeight() > MAX_SPAWN_HEIGHT) {
            errors.add(path + ".spawn_height must be <= " + MAX_SPAWN_HEIGHT);
        }
        if (launch.spawnScatter() < 0.0D) {
            errors.add(path + ".spawn_scatter must be >= 0");
        } else if (launch.spawnScatter() > MAX_HORIZONTAL_DISTANCE) {
            errors.add(path + ".spawn_scatter must be <= " + MAX_HORIZONTAL_DISTANCE);
        }
        if (launch.power() <= 0.0F) {
            errors.add(path + ".power must be > 0");
        } else if (launch.power() > MAX_POWER) {
            errors.add(path + ".power must be <= " + MAX_POWER);
        }
        if (launch.spread() < 0.0F) {
            errors.add(path + ".spread must be >= 0");
        } else if (launch.spread() > MAX_SPREAD) {
            errors.add(path + ".spread must be <= " + MAX_SPREAD);
        }
    }

    private static boolean validSoundOffset(int offset) {
        return offset >= StratagemLaunchSpec.MIN_SOUND_OFFSET && offset <= StratagemLaunchSpec.MAX_SOUND_OFFSET;
    }

    public static boolean validSoundId(ResourceLocation id) {
        return !id.getNamespace().isEmpty() && !id.getPath().isEmpty()
                && ResourceLocation.isValidNamespace(id.getNamespace()) && ResourceLocation.isValidPath(id.getPath());
    }

    private static void validateBallisticOverride(String path, float value, ValidationErrors errors) {
        if (!Float.isFinite(value) || value < 0 || value > MAX_BALLISTIC_OVERRIDE) {
            errors.messages.add(Component.translatable("validation.cbc_stratagems.ballistic_override", path, MAX_BALLISTIC_OVERRIDE));
        }
    }

    public static boolean commandsConflict(List<StratagemCommand> left, List<StratagemCommand> right) {
        return isPrefix(left, right) || isPrefix(right, left);
    }

    private static boolean isPrefix(List<StratagemCommand> possiblePrefix, List<StratagemCommand> command) {
        if (possiblePrefix.size() > command.size()) {
            return false;
        }
        for (int i = 0; i < possiblePrefix.size(); i++) {
            if (possiblePrefix.get(i) != command.get(i)) {
                return false;
            }
        }
        return true;
    }
}
