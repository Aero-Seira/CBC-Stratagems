package com.aeroseira.cbcstratagems.stratagem;

import com.aeroseira.cbcstratagems.CBCStratagems;
import com.aeroseira.cbcstratagems.network.ClientboundStratagemImportResultPacket;
import com.aeroseira.cbcstratagems.network.ServerboundImportCustomStratagemsPacket;
import com.aeroseira.cbcstratagems.network.ServerboundSaveCustomStratagemPacket;
import com.aeroseira.cbcstratagems.stratagem.StratagemCustomManager.ImportRequest;
import io.netty.buffer.Unpooled;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.UUID;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.network.connection.ConnectionType;

@GameTestHolder("minecraft")
@PrefixGameTestTemplate(false)
public class StratagemImportGameTests {
    private static final String EMPTY = "bastion/mobs/empty";

    @GameTest(template = EMPTY)
    public static void customLegacyExplosionChoices(GameTestHelper test) throws IOException {
        try (var stream = StratagemImportGameTests.class.getResourceAsStream("/fixtures/stratagem-transfer.json")) {
            var json = com.google.gson.JsonParser.parseReader(new java.io.InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
            var launch = json.getAsJsonObject("fire_plan").getAsJsonArray("volleys").get(0).getAsJsonObject().getAsJsonObject("launch");
            for (String event : List.of("impact_heavy_synth", "impact_super_heavy_silo", "impact_airburst_legacy", "impact_cluster_bomblet_legacy")) {
                var id = CBCStratagems.id(event);
                launch.addProperty("explosion_sound", id.toString());
                var definition = StratagemTransfer.parseJson(json.toString(), CBCStratagems.id("custom/audio")).definition().orElseThrow();
                var selected = definition.firePlan().volleys().getFirst().launch().explosionSound().orElseThrow();
                test.assertTrue(id.equals(selected) && net.minecraft.core.registries.BuiltInRegistries.SOUND_EVENT
                        .getOptional(id).orElseThrow() == ProjectileAudio.resolve(selected), "registered custom explosion " + id);
            }
        }
        test.succeed();
    }

    @GameTest(template = EMPTY)
    public static void importModernStratagem(GameTestHelper test) throws IOException {
        var server = test.getLevel().getServer();
        String name = "transfer_test/" + UUID.randomUUID();
        var id = CBCStratagems.id("custom/" + name);
        var freshId = CBCStratagems.id("custom/" + name + "_draft");
        try (var stream = StratagemImportGameTests.class.getResourceAsStream("/fixtures/stratagem-transfer.json")) {
            var raw = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
            for (String field : List.of("fire_sound_offset_ticks", "incoming_sound_offset_ticks")) {
                for (int invalid : List.of(-401, 201)) {
                    var json = com.google.gson.JsonParser.parseString(raw).getAsJsonObject();
                    json.getAsJsonObject("fire_plan").getAsJsonArray("volleys").get(0).getAsJsonObject()
                            .getAsJsonObject("launch").addProperty(field, invalid);
                    var rejected = StratagemTransfer.parseJson(json.toString(), id);
                    test.assertTrue(rejected.definition().isEmpty() && rejected.errors().stream().anyMatch(error ->
                            key(error).equals("validation.cbc_stratagems.sound_offset")), "signed offset range " + field);
                }
            }
            var parsed = StratagemTransfer.parseJson(raw, id);
            test.assertTrue(parsed.errors().isEmpty(), "fixture must validate: " + parsed.errors());
            var definition = parsed.definition().orElseThrow();
            var single = StratagemCustomManager.importCustomBatch(server, List.of(new ImportRequest(definition, false, false)));
            test.assertTrue(single.importedIds().equals(List.of(id)) && single.failedCount() == 0, "single import");
            test.assertTrue(StratagemRegistry.get(id).orElseThrow().equals(definition), "active after reload");
            var directory = server.getWorldPath(LevelResource.ROOT).resolve("cbc_stratagems/stratagems");
            var stored = Files.readString(directory.resolve(name + ".json"), StandardCharsets.UTF_8);
            var builtIn = CBCStratagems.id(name);
            test.assertTrue(StratagemTransfer.parseJson(stored, builtIn).definition().orElseThrow().equals(definition.withId(builtIn)),
                    "world file validates as a built-in datapack definition");

            var json = StratagemTransfer.encode(StratagemRegistry.get(id).orElseThrow());
            var copy = StratagemTransfer.parseJson(json, freshId).definition().orElseThrow();
            var result = StratagemCustomManager.importCustomBatch(server, List.of(new ImportRequest(copy, false, false),
                    new ImportRequest(copy, true, false)));
            test.assertTrue(result.importedIds().equals(List.of(freshId)) && result.failedCount() == 1, "only disabled copy accepted");
            test.assertTrue(StratagemCustomManager.isDisabled(freshId) && !StratagemRegistry.contains(freshId), "draft stays inactive");
            test.assertTrue(StratagemCustomManager.getKnownDefinition(freshId).orElseThrow().firePlan().equals(definition.firePlan()), "identical plan");
            var enable = StratagemCustomManager.setDisabled(server, freshId, false);
            test.assertTrue(enable.status() == StratagemCustomManager.ActionStatus.FAILED
                    && key(enable.errors().getFirst()).equals("screen.cbc_stratagems.editor.command_conflict_with"), "enable explains conflict");

            var changed = new StratagemDefinition(id, Component.literal("改名"), definition.icon(), definition.command(),
                    32, 9, definition.firePlan());
            var overwrite = StratagemCustomManager.importCustomBatch(server, List.of(
                    new ImportRequest(changed, false, false), new ImportRequest(changed, false, true)));
            test.assertTrue(overwrite.importedIds().equals(List.of(id)) && overwrite.failedCount() == 1, "overwrite flag controls duplicates");
            test.assertTrue(key(overwrite.failures().getFirst().errors().getFirst()).equals("screen.cbc_stratagems.editor.id_exists"), "duplicate error");
            test.assertTrue(StratagemRegistry.get(id).orElseThrow().equals(changed), "replacement persisted and active");

            var buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), test.getLevel().registryAccess(), ConnectionType.NEOFORGE);
            try {
                var packet = new ServerboundImportCustomStratagemsPacket(List.of(new ServerboundSaveCustomStratagemPacket(copy.summary(), true, false)));
                ServerboundImportCustomStratagemsPacket.STREAM_CODEC.encode(buf, packet);
                test.assertTrue(packet.equals(ServerboundImportCustomStratagemsPacket.STREAM_CODEC.decode(buf)), "import wire round trip");
                var reply = new ClientboundStratagemImportResultPacket(1, 1, result.importedIds(), enable.errors());
                ClientboundStratagemImportResultPacket.STREAM_CODEC.encode(buf, reply);
                test.assertTrue(reply.equals(ClientboundStratagemImportResultPacket.STREAM_CODEC.decode(buf)) && !buf.isReadable(), "result wire round trip");
            } finally {
                buf.release();
            }
        } finally {
            StratagemCustomManager.deleteCustom(server, freshId);
            StratagemCustomManager.deleteCustom(server, id);
        }
        test.succeed();
    }

    @GameTest(template = EMPTY)
    public static void mixedImportProtectsDatapackAndCommands(GameTestHelper test) {
        var server = test.getLevel().getServer();
        var base = StratagemRegistry.get(CBCStratagems.id("orbital_precision_strike")).orElseThrow();
        String root = "custom/transfer_test/" + UUID.randomUUID();
        var reserved = CBCStratagems.id(root + "/reserved");
        var a = CBCStratagems.id(root + "/first");
        var shadow = CBCStratagems.id(root + "/prefix");
        var invalid = CBCStratagems.id(root + "/invalid");
        var draft = CBCStratagems.id(root + "/draft");
        var packs = new LinkedHashMap<ResourceLocation, StratagemDefinition>();
        StratagemCustomManager.terminalEntries().stream().filter(e -> !e.custom()).forEach(e -> packs.put(e.id(), e.definition().definition()));
        var augmented = new LinkedHashMap<>(packs);
        var reservedDefinition = withCommand(base, reserved, List.of(StratagemCommand.LEFT, StratagemCommand.DOWN));
        augmented.put(reserved, reservedDefinition);
        try {
            StratagemCustomManager.replaceDatapackDefinitions(server, augmented);
            var first = withCommand(base, a, List.of(StratagemCommand.LEFT, StratagemCommand.RIGHT));
            var conflict = withCommand(base, shadow, List.of(StratagemCommand.LEFT, StratagemCommand.RIGHT, StratagemCommand.UP));
            var result = StratagemCustomManager.importCustomBatch(server, List.of(
                    new ImportRequest(first, false, true), new ImportRequest(conflict, false, false),
                    new ImportRequest(withCommand(base, invalid, List.of()), true, false),
                    new ImportRequest(base, true, true), new ImportRequest(base.withId(reserved), true, true),
                    new ImportRequest(conflict.withId(draft), true, false)));
            test.assertTrue(result.importedIds().equals(List.of(a, draft)) && result.failedCount() == 4, "mixed result order and counts");
            var failures = result.failures();
            test.assertTrue(failures.stream().map(StratagemCustomManager.ImportFailure::id).toList()
                    .equals(List.of(shadow, invalid, base.id(), reserved)), "failed IDs in request order");
            test.assertTrue(key(failures.get(0).errors().getFirst()).equals("screen.cbc_stratagems.editor.command_conflict_with"), "batch prefix");
            test.assertTrue(failures.get(1).errors().getFirst().getString().contains("command must not be empty"), "validator diagnostic");
            test.assertTrue(key(failures.get(2).errors().getFirst()).equals("screen.cbc_stratagems.editor.id_exists"), "built-in rejected");
            test.assertTrue(key(failures.get(3).errors().getFirst()).equals("screen.cbc_stratagems.editor.id_exists"), "datapack owns custom path");
            test.assertTrue(StratagemRegistry.get(reserved).orElseThrow().equals(reservedDefinition), "datapack unchanged");
            test.assertTrue(StratagemRegistry.contains(a) && !StratagemRegistry.contains(draft), "accepted entries have requested states");
        } finally {
            StratagemCustomManager.deleteCustom(server, a);
            StratagemCustomManager.deleteCustom(server, draft);
            StratagemCustomManager.replaceDatapackDefinitions(server, packs);
        }
        test.succeed();
    }

    private static StratagemDefinition withCommand(StratagemDefinition base, ResourceLocation id, List<StratagemCommand> command) {
        return new StratagemDefinition(id, base.name(), base.icon(), command, base.cooldownTicks(), base.countdownTicks(), base.firePlan());
    }

    private static String key(Component error) {
        return ((TranslatableContents)error.getContents()).getKey();
    }
}
