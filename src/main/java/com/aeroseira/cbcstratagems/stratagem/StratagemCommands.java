package com.aeroseira.cbcstratagems.stratagem;

import com.aeroseira.cbcstratagems.network.ClientboundStratagemImpactFxPacket;
import com.aeroseira.cbcstratagems.registry.ModDataComponents;
import com.aeroseira.cbcstratagems.registry.ModItems;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.ResourceLocationArgument;
import net.minecraft.commands.arguments.coordinates.Vec3Argument;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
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
        event.getDispatcher().register(Commands.literal("cbcstratagems")
                .requires(source -> source.hasPermission(2))
                .then(Commands.literal("debug").then(impact))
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

        ItemStack stack = new ItemStack(ModItems.STRATAGEM_LICENSE.get(), count);
        stack.set(ModDataComponents.LICENSE_STRATAGEM, stratagemId);
        if (!player.getInventory().add(stack)) {
            player.drop(stack, false);
        }

        player.displayClientMessage(Component.translatable("message.cbc_stratagems.command.license_given", count, stratagemId.toString()), false);
        return count;
    }
}
