package com.aeroseira.cbcstratagems.registry;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.stream.Collectors;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.Test;

class SoundAssetsTest {
    private static final String ASSETS = "/assets/cbc_stratagems/";

    private static JsonObject json(String path) throws IOException {
        try (var stream = SoundAssetsTest.class.getResourceAsStream(path)) {
            assertNotNull(stream, path);
            return JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }

    private static String path(JsonElement voice) {
        String id = (voice.isJsonObject() ? voice.getAsJsonObject().get("name") : voice).getAsString();
        assertTrue(id.matches("cbc_stratagems:[a-z0-9_]+(/[a-z0-9_]+)*"), id);
        return ASSETS + "sounds/" + id.substring(id.indexOf(':') + 1) + ".ogg";
    }

    @Test
    void releaseZipContainsTheDeclaredVorbisMasters() throws IOException {
        var raw = java.nio.file.Path.of(System.getProperty("cbc.sourceAssets"));
        var expanded = java.nio.file.Path.of(System.getProperty("cbc.overrideAssets"));
        try (var zip = new java.util.zip.ZipFile(System.getProperty("cbc.audioPack"));
             var jar = new java.util.zip.ZipFile(System.getProperty("cbc.releaseJar"))) {
            for (var file : java.util.List.of("pack.mcmeta", "assets/cbc_stratagems/sounds.json")) {
                try (var stream = zip.getInputStream(zip.getEntry(file));
                     var source = getClass().getResourceAsStream("/audio_override/" + file)) {
                    assertArrayEquals(source.readAllBytes(),
                            stream.readAllBytes(), file);
                }
            }
            assertNotNull(zip.getEntry("README.md"));
            try (var mod = getClass().getResourceAsStream(ASSETS + "sounds.json");
                 var manifest = zip.getInputStream(zip.getEntry((ASSETS + "sounds.json").substring(1)))) {
                var bytes = manifest.readAllBytes();
                assertArrayEquals(mod.readAllBytes(), bytes);
                var path = (ASSETS + "sounds.json").substring(1);
                assertArrayEquals(java.nio.file.Files.readAllBytes(raw.resolve(path)), bytes);
                assertArrayEquals(java.nio.file.Files.readAllBytes(expanded.resolve(path)), bytes);
                try (var packed = jar.getInputStream(jar.getEntry(path))) {
                    assertArrayEquals(packed.readAllBytes(), bytes);
                }
            }
            var names = new HashSet<String>();
            for (var event : json(ASSETS + "sounds.json").entrySet())
                for (var voice : event.getValue().getAsJsonObject().getAsJsonArray("sounds"))
                    names.add(path(voice));
            assertEquals(128, names.size());
            assertEquals(names.size(), jar.stream().filter(e -> e.getName().endsWith(".ogg")).count());
            for (var root : java.util.List.of(raw, expanded)) {
                try (var files = java.nio.file.Files.walk(root.resolve("assets/cbc_stratagems/sounds"))) {
                    assertEquals(names.size(), files.filter(f -> f.toString().endsWith(".ogg")).count());
                }
            }
            assertEquals(names.size(), zip.stream().filter(e -> e.getName().endsWith(".ogg")).count());
            for (String path : names) {
                try (var master = getClass().getResourceAsStream(path);
                     var voice = zip.getInputStream(zip.getEntry(path.substring(1)))) {
                    var bytes = voice.readAllBytes();
                    assertArrayEquals(java.nio.file.Files.readAllBytes(raw.resolve(path.substring(1))), bytes, path);
                    assertArrayEquals(java.nio.file.Files.readAllBytes(expanded.resolve(path.substring(1))), bytes, path);
                    try (var packed = jar.getInputStream(jar.getEntry(path.substring(1)))) {
                        assertArrayEquals(packed.readAllBytes(), bytes, path);
                    }
                    assertNotNull(master, path);
                    assertArrayEquals(master.readAllBytes(), bytes, path);
                    assertEquals("OggS", new String(bytes, 0, 4, StandardCharsets.US_ASCII), path);
                    int header = 27 + Byte.toUnsignedInt(bytes[26]);
                    assertEquals("\u0001vorbis", new String(bytes, header, 7, StandardCharsets.US_ASCII), path);
                    assertEquals(1, bytes[header + 11], path);
                    assertEquals(44100, ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).getInt(header + 12), path);
                }
            }
        }
    }

    @Test
    void layeredAndLegacyEventsPreloadEveryVariant() throws IOException {
        var manifest = json(ASSETS + "sounds.json");
        var variants = java.util.Map.of("impact_120mm", 3, "impact_heavy", 3, "impact_super_heavy", 3,
                "impact_airburst", 3, "impact_cluster_bomblet", 6, "orbital_airburst_incoming", 4,
                "impact_heavy_synth", 1, "impact_super_heavy_silo", 1, "impact_airburst_legacy", 3,
                "impact_cluster_bomblet_legacy", 6);
        for (var entry : variants.entrySet()) {
            String event = entry.getKey();
            var voices = manifest.getAsJsonObject(event).getAsJsonArray("sounds");
            assertEquals(entry.getValue().intValue(), voices.size(), event);
            for (int i = 0; i < voices.size(); i++) {
                var voice = voices.get(i);
                String file = ASSETS + "sounds/" + event + (i == 0 ? "" : "_" + (i + 1)) + ".ogg";
                assertEquals(file, path(voice));
                assertTrue(voice.getAsJsonObject().get("preload").getAsBoolean(), file);
            }
        }
    }

    @Test
    void allShippedVoicesMeetMinecraftDecoderPeakCeilings() throws IOException {
        var checked = new HashSet<String>();
        for (var entry : json(ASSETS + "sounds.json").entrySet()) {
            for (var voice : entry.getValue().getAsJsonObject().getAsJsonArray("sounds")) {
                String file = path(voice);
                if (!checked.add(file)) continue;
                try (var sound = new net.minecraft.client.sounds.JOrbisAudioStream(getClass().getResourceAsStream(file))) {
                    float[] peak = {0};
                    while (sound.readChunk(sample -> peak[0] = Math.max(peak[0], Math.abs(sample)))) {
                        // Drain the complete stream, including the final Vorbis window.
                    }
                    double db = 20 * Math.log10(peak[0]);
                    double ceiling = entry.getKey().equals("impact_cluster_bomblet") ? -5.0 : -1.50;
                    assertTrue(Float.isFinite(peak[0]) && peak[0] > 0 && db <= ceiling, file + " " + db);
                }
            }
        }
        assertEquals(128, checked.size());
    }

    @Test
    void registeredSoundsHaveVoicesAndTranslatedSubtitles() throws IOException {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        var names = ModSoundEvents.SOUND_EVENTS.getEntries().stream()
                .map(holder -> holder.getId().getPath()).collect(Collectors.toSet());
        var manifest = json(ASSETS + "sounds.json");
        var english = json(ASSETS + "lang/en_us.json");
        var chinese = json(ASSETS + "lang/zh_cn.json");
        var sounds = ModSoundEvents.definitions;
        assertEquals(384F, sounds.get("orbital_incoming").getRange(1));
        for (String cue : java.util.List.of("orbital_fire", "railcannon_fire", "eagle_flyby", "eagle_engine", "eagle_strafe"))
            assertEquals(640F, sounds.get(cue).getRange(1), cue);
        assertEquals(320F, sounds.get("hellbomb_impact").getRange(1));
        var armed = manifest.getAsJsonObject("hellbomb_impact").getAsJsonArray("sounds");
        assertEquals(1, armed.size());
        assertEquals(ASSETS + "sounds/hellbomb_impact.ogg", path(armed.get(0)));
        var blast = manifest.getAsJsonObject("impact_fission").getAsJsonArray("sounds").get(0).getAsJsonObject();
        assertEquals(640, blast.get("attenuation_distance").getAsInt());
        assertTrue(blast.get("preload").getAsBoolean());
        assertEquals("Hellbomb arms", english.get("subtitles.cbc_stratagems.hellbomb_impact").getAsString());
        assertEquals("地狱火炸弹启动倒计时", chinese.get("subtitles.cbc_stratagems.hellbomb_impact").getAsString());
        assertEquals(55, names.size());
        assertEquals(names, manifest.keySet());
        for (String name : names) {
            var event = manifest.getAsJsonObject(name);
            var subtitle = event.get("subtitle").getAsString();
            assertEquals("subtitles.cbc_stratagems." + name, subtitle);
            assertTrue(english.has(subtitle) && !english.get(subtitle).getAsString().isBlank(), subtitle);
            assertTrue(chinese.has(subtitle) && !chinese.get(subtitle).getAsString().isBlank(), subtitle);
            var voices = event.getAsJsonArray("sounds");
            assertFalse(voices.isEmpty(), name);
            if (name.equals("impact_strafe")) assertEquals(6, voices.size());
            if (name.equals("input")) assertEquals(8, voices.size());
            var unique = new HashSet<String>();
            for (var voice : voices) {
                assertTrue(unique.add(path(voice)), name);
                int range = voice.getAsJsonObject().get("attenuation_distance").getAsInt();
                assertTrue(range >= 64, name);
                assertEquals(range, ModSoundEvents.definitions.get(name).getRange(.01f), name);
                assertEquals(range, ModSoundEvents.definitions.get(name).getRange(16), name);
            }
        }
    }

    @Test
    void personalPackOverridesEveryBuiltInDefinition() throws IOException {
        var pack = json("/audio_override/pack.mcmeta").getAsJsonObject("pack");
        assertEquals(34, pack.get("pack_format").getAsInt());
        var overrides = json("/audio_override" + ASSETS + "sounds.json");
        var builtIn = json(ASSETS + "sounds.json");
        assertEquals(builtIn.keySet(), overrides.keySet());
        for (String name : builtIn.keySet()) {
            var definition = overrides.getAsJsonObject(name);
            assertTrue(definition.get("replace").getAsBoolean(), name);
            assertEquals(builtIn.get(name), definition, name);
        }
    }
}
