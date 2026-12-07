package com.aeroseira.cbcstratagems.stratagem;

import static org.junit.jupiter.api.Assertions.*;

import com.aeroseira.cbcstratagems.stratagem.StratagemProjectileStackSpec.FluidSpec;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import net.minecraft.SharedConstants;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class StratagemTransferTest {
    @TempDir Path directory;
    private static final ResourceLocation CUSTOM = ResourceLocation.parse("cbc_stratagems:custom/orbital/test");
    private static final ResourceLocation BUILTIN = ResourceLocation.parse("cbc_stratagems:orbital/test");

    private StratagemDefinition fixture() throws IOException {
        try (var stream = getClass().getResourceAsStream("/fixtures/stratagem-transfer.json")) {
            assertNotNull(stream);
            return StratagemDefinition.decode(CUSTOM, JsonParser.parseString(new String(stream.readAllBytes(), StandardCharsets.UTF_8))).getOrThrow();
        }
    }

    @Test
    void modernPlanExportsDirectlyAsDatapackJson() throws IOException {
        var original = fixture();
        var file = StratagemTransfer.exportDefinition(directory, original);
        assertEquals(directory.resolve("orbital/test.json"), file);
        String raw = Files.readString(file, StandardCharsets.UTF_8);
        assertEquals(raw, StratagemTransfer.readJson(directory, file));
        assertTrue(raw.contains("轨道 <测试> & 火力"));
        assertTrue(raw.startsWith("{\n  \""));
        assertTrue(raw.endsWith("\n"));
        var json = JsonParser.parseString(raw);
        assertEquals(Set.of("name", "icon", "command", "countdown_ticks", "cooldown_ticks", "fire_plan"), json.getAsJsonObject().keySet());
        for (var id : List.of(CUSTOM, BUILTIN)) assertEquals(original.withId(id), StratagemDefinition.decode(id, json).getOrThrow());
    }

    @Test
    void allFourSoundIdsSurviveFileExportAndImport() throws IOException {
        var original = fixture();
        var saved = StratagemTransfer.exportDefinition(directory, original);
        var imported = StratagemDefinition.decode(CUSTOM, JsonParser.parseString(StratagemTransfer.readJson(directory, saved))).getOrThrow();
        var launch = imported.firePlan().volleys().getFirst().launch();
        assertEquals(-16, launch.fireSoundOffsetTicks());
        assertEquals(Optional.of(18), launch.incomingSoundOffsetTicks());
        assertEquals("test:custom/fire", launch.fireSound().orElseThrow().toString());
        assertEquals("test:custom/incoming", launch.incomingSound().orElseThrow().toString());
        assertEquals("test:custom/contact", launch.impactSound().orElseThrow().toString());
        assertEquals("test:custom/blast", launch.explosionSound().orElseThrow().toString());
    }

    @Test
    void optionalPotionFieldsSurviveCodecAndFileTransfer() throws IOException {
        var old = JsonParser.parseString("""
                {"id":"minecraft:lava","amount":1000}
                """);
        assertEquals(new FluidSpec(ResourceLocation.parse("minecraft:lava"), 1000),
                FluidSpec.CODEC.parse(JsonOps.INSTANCE, old).getOrThrow());
        var plan = JsonParser.parseString(StratagemTransfer.encode(fixture())).getAsJsonObject();
        var projectile = plan.getAsJsonObject("fire_plan").getAsJsonArray("volleys").get(0).getAsJsonObject()
                .getAsJsonObject("projectile_stack");
        for (var spec : List.of(new FluidSpec(ResourceLocation.parse("minecraft:lava"), 1000),
                new FluidSpec(ResourceLocation.parse("create:potion"), 1000, Optional.of(ResourceLocation.parse("minecraft:strong_poison")), Optional.empty()),
                new FluidSpec(ResourceLocation.parse("create:potion"), 1000, Optional.empty(), Optional.of("splash")),
                new FluidSpec(ResourceLocation.parse("create:potion"), 1000, Optional.of(ResourceLocation.parse("minecraft:harming")), Optional.of("lingering")))) {
            var json = FluidSpec.CODEC.encodeStart(JsonOps.INSTANCE, spec).getOrThrow().getAsJsonObject();
            assertEquals(spec.potion().isPresent(), json.has("potion"));
            assertEquals(spec.bottleType().isPresent(), json.has("bottle_type"));
            assertEquals(spec, FluidSpec.CODEC.parse(JsonOps.INSTANCE, json).getOrThrow());
            projectile.add("fluid", json);
            var original = StratagemDefinition.decode(CUSTOM, plan).getOrThrow();
            var file = StratagemTransfer.exportDefinition(directory, original);
            var exported = JsonParser.parseString(StratagemTransfer.readJson(directory, file));
            assertEquals(plan, exported);
            assertEquals(spec, StratagemDefinition.decode(CUSTOM, exported).getOrThrow().firePlan()
                    .volleys().getFirst().projectileStack().fluid().orElseThrow());
        }
    }

    @Test
    void validatesPotionRegistryAndBottleSettings() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        var potion = ResourceLocation.parse("create:potion");
        var lava = ResourceLocation.parse("minecraft:lava");
        var poison = Optional.of(ResourceLocation.parse("minecraft:poison"));
        assertEquals(List.of(), potionErrors(new FluidSpec(potion, 1, poison, Optional.of("splash"))));
        assertEquals(List.of("unknown_potion"), potionErrors(new FluidSpec(potion, 1,
                Optional.of(ResourceLocation.parse("test:absent")), Optional.empty())));
        assertEquals(List.of("potion_fluid"), potionErrors(new FluidSpec(lava, 1, poison, Optional.empty())));
        assertEquals(List.of("potion_fluid"), potionErrors(new FluidSpec(lava, 1, Optional.empty(), Optional.of("regular"))));
        assertEquals(List.of("bottle_type"), potionErrors(new FluidSpec(potion, 1, poison, Optional.of("other"))));
    }

    private static List<String> potionErrors(FluidSpec fluid) {
        List<Component> errors = new ArrayList<>();
        StratagemValidator.validatePotionSettings("fluid", fluid, errors);
        return errors.stream().map(message -> ((TranslatableContents) message.getContents()).getKey()
                .substring("validation.cbc_stratagems.".length())).toList();
    }

    @Test
    void exportsOnlyCustomEntriesAndDiscoversSortedFiles() throws IOException {
        var original = fixture();
        var second = original.withId(StratagemTransfer.customId("a.json"));
        var files = StratagemTransfer.exportAllCustom(directory, List.of(
                StratagemTerminalEntry.fromDefinition(original.withId(BUILTIN), false, false),
                StratagemTerminalEntry.fromDefinition(original, true, true),
                StratagemTerminalEntry.fromDefinition(second, true, false)));
        assertEquals(List.of(directory.resolve("a.json"), directory.resolve("orbital/test.json")), files);
        Files.writeString(directory.resolve("readme.txt"), "ignored");
        assertEquals(files, StratagemTransfer.listJsonFiles(directory));
        assertEquals(CUSTOM, StratagemTransfer.customId(StratagemTransfer.relativeName(directory, files.getLast())));
    }

    @Test
    void filenameRulesRejectAmbiguousOrEscapingPaths() {
        assertEquals("orbital/test.json", StratagemTransfer.filename(BUILTIN));
        assertEquals("orbital/test.json", StratagemTransfer.filename(CUSTOM));
        assertEquals("other/a/b.json", StratagemTransfer.filename(ResourceLocation.parse("other:a/b")));
        for (var invalid : List.of("../escape.json", "/absolute.json", "bad//id.json", "a/./b.json", ".json",
                "a/.json", "Bad.json", "file.txt", "a\\b.json", "C:/file.json")) {
            assertThrows(IllegalArgumentException.class, () -> StratagemTransfer.customId(invalid), invalid);
        }
        assertThrows(IllegalArgumentException.class, () -> StratagemTransfer.filename(ResourceLocation.parse("cbc_stratagems:custom/../escape")));
    }

    @Test
    void rejectsMalformedAndOversizedInputs() throws IOException {
        for (String raw : List.of("{", "[]", "{}", "中".repeat(StratagemTransfer.MAX_BYTES / 3 + 1))) {
            var parsed = StratagemTransfer.parseJson(raw, CUSTOM);
            assertTrue(parsed.definition().isEmpty());
            assertFalse(parsed.errors().isEmpty());
        }
        String valid = StratagemTransfer.encode(fixture());
        assertTrue(StratagemTransfer.parseJson(valid.replace("\"name\"", "name"), CUSTOM).definition().isEmpty());
        var semantic = JsonParser.parseString(valid).getAsJsonObject();
        semantic.getAsJsonObject("fire_plan").getAsJsonArray("volleys").asList().clear();
        var invalid = StratagemTransfer.parseJson(semantic.toString(), CUSTOM);
        assertTrue(invalid.definition().isEmpty());
        assertTrue(invalid.errors().getFirst().getString().contains("volleys"));
        Path file = directory.resolve("large.json");
        Files.write(file, new byte[StratagemTransfer.MAX_BYTES + 1]);
        assertThrows(IOException.class, () -> StratagemTransfer.readJson(directory, file));
    }

    @Test
    void symlinkCannotRedirectReadOrWrite() throws IOException {
        Path base = Files.createDirectory(directory.resolve("exports"));
        Path outside = Files.createDirectory(directory.resolve("other"));
        Files.createSymbolicLink(base.resolve("orbital"), outside);
        Files.writeString(outside.resolve("test.json"), "original");
        assertThrows(IOException.class, () -> StratagemTransfer.exportDefinition(base, fixture()));
        assertThrows(IOException.class, () -> StratagemTransfer.readJson(base, base.resolve("orbital/test.json")));
        assertTrue(StratagemTransfer.listJsonFiles(base).isEmpty());
        assertEquals("original", Files.readString(outside.resolve("test.json")));
    }
}
