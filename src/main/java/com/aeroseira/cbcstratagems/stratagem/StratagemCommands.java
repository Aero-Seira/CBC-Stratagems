package com.aeroseira.cbcstratagems.stratagem;

import com.aeroseira.cbcstratagems.destruction.StrikeDestructionManager;
import com.aeroseira.cbcstratagems.network.ClientboundStratagemImpactFxPacket;
import com.aeroseira.cbcstratagems.item.StratagemLicenseItem;
import com.aeroseira.cbcstratagems.player.PlayerStratagemDataManager;
import com.aeroseira.cbcstratagems.registry.ModConfigs;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import java.util.Collection;
import java.util.List;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.ResourceLocationArgument;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.commands.arguments.coordinates.Vec3Argument;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

public final class StratagemCommands {
    private StratagemCommands() {
    }

    public static void register() {
        NeoForge.EVENT_BUS.addListener(StratagemCommands::registerCommands);
    }

    private static void registerCommands(RegisterCommandsEvent event) {
        var impact = Commands.literal("impactfx")
                .executes(ctx -> preview(ctx.getSource(), StrikeImpactVfxPreset.SUPER_HEAVY, null));
        impact.then(Commands.argument("pos", Vec3Argument.vec3()).executes(ctx ->
                preview(ctx.getSource(), StrikeImpactVfxPreset.SUPER_HEAVY, Vec3Argument.getVec3(ctx, "pos"))));
        for (var preset : StrikeImpactVfxPreset.values()) {
            for (String name : preset.commandNames) {
                impact.then(Commands.literal(name)
                        .executes(ctx -> preview(ctx.getSource(), preset, null))
                        .then(Commands.argument("pos", Vec3Argument.vec3()).executes(ctx ->
                                preview(ctx.getSource(), preset, Vec3Argument.getVec3(ctx, "pos")))));
            }
        }
        var blast = Commands.literal("blast");
        for (var preset : List.of(StrikeImpactVfxPreset.HEAVY, StrikeImpactVfxPreset.SUPER_HEAVY)) {
            String name = preset == StrikeImpactVfxPreset.HEAVY ? "380mm" : "500kg";
            blast.then(Commands.literal(name)
                    .executes(ctx -> blast(ctx.getSource(), preset, name, ctx.getSource().getPosition()))
                    .then(Commands.argument("pos", Vec3Argument.vec3()).executes(ctx ->
                            blast(ctx.getSource(), preset, name, Vec3Argument.getVec3(ctx, "pos")))));
        }
        event.getDispatcher().register(Commands.literal("cbcstratagems")
                .requires(source -> source.hasPermission(2))
                .then(Commands.literal("debug").then(impact).then(blast)
                        .then(Commands.literal("nocooldown")
                                .then(Commands.argument("enabled", BoolArgumentType.bool())
                                        .executes(ctx -> setNoCooldown(ctx.getSource(), BoolArgumentType.getBool(ctx, "enabled"))))))
                .then(Commands.literal("unlock")
                        .then(Commands.argument("targets", EntityArgument.players())
                                .then(Commands.literal("all").executes(ctx -> unlock(ctx.getSource(), EntityArgument.getPlayers(ctx, "targets"),
                                        StratagemRegistry.definitions().stream().map(StratagemDefinition::id).toList())))
                                .then(Commands.argument("stratagem", ResourceLocationArgument.id())
                                        .suggests(STRATAGEM_ID_SUGGESTIONS)
                                        .executes(ctx -> unlockOne(ctx.getSource(), EntityArgument.getPlayers(ctx, "targets"),
                                                ResourceLocationArgument.getId(ctx, "stratagem"))))))
                .then(Commands.literal("resetcooldown")
                        .then(Commands.argument("targets", EntityArgument.players())
                                .executes(ctx -> resetCooldowns(ctx.getSource(), EntityArgument.getPlayers(ctx, "targets")))))
                .then(Commands.literal("license")
                        .then(Commands.argument("stratagem", ResourceLocationArgument.id())
                                .suggests(STRATAGEM_ID_SUGGESTIONS)
                                .executes(context -> giveLicense(context.getSource().getPlayerOrException(), ResourceLocationArgument.getId(context, "stratagem"), 1))
                                .then(Commands.argument("count", IntegerArgumentType.integer(1, 64))
                                        .executes(context -> giveLicense(
                                                context.getSource().getPlayerOrException(),
                                                ResourceLocationArgument.getId(context, "stratagem"),
                                                IntegerArgumentType.getInteger(context, "count")
                                        ))
                                )
                        )
                )
        );
    }

    private static final SuggestionProvider<CommandSourceStack> STRATAGEM_ID_SUGGESTIONS = (context, builder) ->
            SharedSuggestionProvider.suggestResource(
                    StratagemRegistry.definitions().stream().map(StratagemDefinition::id),
                    builder
            );

    private static int unlockOne(CommandSourceStack source, Collection<ServerPlayer> targets, ResourceLocation id) {
        if (!StratagemRegistry.contains(id)) {
            source.sendFailure(Component.translatable("message.cbc_stratagems.license.unknown_stratagem", id.toString()));
            return 0;
        }
        return unlock(source, targets, List.of(id));
    }

    private static int unlock(CommandSourceStack source, Collection<ServerPlayer> targets, List<ResourceLocation> ids) {
        int grants = targets.stream().mapToInt(player -> PlayerStratagemDataManager.unlock(player, ids)).sum();
        source.sendSuccess(() -> Component.translatable("message.cbc_stratagems.command.unlock", grants, targets.size()), true);
        return grants;
    }

    private static int resetCooldowns(CommandSourceStack source, Collection<ServerPlayer> targets) {
        targets.forEach(PlayerStratagemDataManager::resetCooldowns);
        source.sendSuccess(() -> Component.translatable("message.cbc_stratagems.command.reset_cooldown", targets.size()), true);
        return targets.size();
    }

    private static int setNoCooldown(CommandSourceStack source, boolean enabled) {
        ModConfigs.NO_COOLDOWN.set(enabled);
        ModConfigs.NO_COOLDOWN.save();
        source.sendSuccess(() -> Component.translatable(enabled ? "message.cbc_stratagems.command.no_cooldown_on"
                : "message.cbc_stratagems.command.no_cooldown_off"), true);
        return 1;
    }

    private static int blast(CommandSourceStack source, StrikeImpactVfxPreset preset, String name, Vec3 pos)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        BlockPos block = BlockPos.containing(pos);
        if (!Level.isInSpawnableBounds(block)) throw BlockPosArgument.ERROR_OUT_OF_BOUNDS.create();
        if (!StrikeDestructionManager.trigger(source.getLevel(), pos, preset, null, source.getEntity())) {
            source.sendFailure(Component.translatable("message.cbc_stratagems.command.blast_disabled"));
            return 0;
        }
        ClientboundStratagemImpactFxPacket.broadcast(source.getLevel(), pos, preset);
        source.sendSuccess(() -> Component.translatable("message.cbc_stratagems.command.blast", name,
                block.toShortString()), true);
        return 1;
    }

    private static int preview(CommandSourceStack source, StrikeImpactVfxPreset preset, Vec3 pos)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        if (pos == null) {
            var player = source.getPlayerOrException();
            var hit = player.pick(preset.ring * 1.8, 1, false);
            pos = hit.getLocation();
            if (hit.getType() == HitResult.Type.MISS) {
                var ground = source.getLevel().clip(new ClipContext(pos, pos.add(0, -32, 0),
                        ClipContext.Block.COLLIDER, ClipContext.Fluid.ANY, player));
                if (ground.getType() != HitResult.Type.MISS) pos = ground.getLocation();
            }
        }
        ClientboundStratagemImpactFxPacket.broadcast(source.getLevel(), pos, preset);
        return 1;
    }

    private static int giveLicense(ServerPlayer player, ResourceLocation stratagemId, int count) {
        if (!StratagemRegistry.contains(stratagemId)) {
            player.displayClientMessage(Component.translatable("message.cbc_stratagems.license.unknown_stratagem", stratagemId.toString()), false);
            return 0;
        }

        ItemStack stack = StratagemLicenseItem.bound(stratagemId, count);
        if (!player.getInventory().add(stack)) {
            player.drop(stack, false);
        }

        player.displayClientMessage(Component.translatable("message.cbc_stratagems.command.license_given", count, stratagemId.toString()), false);
        return count;
    }
}
