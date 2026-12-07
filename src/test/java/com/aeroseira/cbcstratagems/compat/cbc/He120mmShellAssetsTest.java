package com.aeroseira.cbcstratagems.compat.cbc;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonParser;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.zip.ZipFile;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

class He120mmShellAssetsTest {
    private static byte[] cbc(String path) throws IOException {
        try (var input = He120mmShellAssetsTest.class.getResourceAsStream("/" + path)) {
            assertNotNull(input, path);
            return input.readAllBytes();
        }
    }

    private static byte[] packaged(ZipFile jar, String nativePath) throws IOException {
        String path = nativePath.replace("/createbigcannons/", "/cbc_stratagems/").replace("he_shell", "he_shell_120mm");
        var entry = jar.getEntry(path);
        assertNotNull(entry, path);
        try (var input = jar.getInputStream(entry)) {
            return input.readAllBytes();
        }
    }

    @Test
    void releaseModelsAndPropertiesMatchTheCbcDependency() throws IOException {
        try (var jar = new ZipFile(System.getProperty("cbc.releaseJar"))) {
            String props = "data/createbigcannons/munition_properties/projectiles/he_shell.json";
            assertArrayEquals(cbc(props), packaged(jar, props));
            for (String path : List.of("blockstates/he_shell", "models/block/he_shell", "models/item/he_shell",
                    "models/item/he_shell_head_fuze", "models/item/he_shell_base_fuze")) {
                String nativePath = "assets/createbigcannons/" + path + ".json";
                String actual = new String(packaged(jar, nativePath), StandardCharsets.UTF_8);
                for (String prefix : List.of("block/", "item/", "block/projectile/")) {
                    actual = actual.replace("cbc_stratagems:" + prefix + "he_shell_120mm", "createbigcannons:" + prefix + "he_shell");
                }
                assertEquals(JsonParser.parseString(new String(cbc(nativePath), StandardCharsets.UTF_8)), JsonParser.parseString(actual), path);
            }
        }
    }

    @Test
    void warheadPaintPreservesUvMaskSteelAndDrivingBand() throws IOException {
        try (var jar = new ZipFile(System.getProperty("cbc.releaseJar"))) {
            for (String face : List.of("he_shell", "he_shell_top")) {
                String path = "assets/createbigcannons/textures/block/projectile/" + face + ".png";
                var original = ImageIO.read(new ByteArrayInputStream(cbc(path)));
                var olive = ImageIO.read(new ByteArrayInputStream(packaged(jar, path)));
                assertEquals(16, olive.getWidth());
                assertEquals(16, olive.getHeight());
                int painted = 0;
                for (int y = 0; y < 16; y++) {
                    for (int x = 0; x < 16; x++) {
                        int before = original.getRGB(x, y), after = olive.getRGB(x, y);
                        assertEquals(before >>> 24, after >>> 24);
                        if (face.equals("he_shell") && y >= 12) assertEquals(before, after);
                        if (before == after) continue;
                        assertTrue((after >> 8 & 255) > (after >> 16 & 255) && (after >> 16 & 255) > (after & 255));
                        painted++;
                    }
                }
                assertTrue(painted >= 60, face);
            }
        }
    }
}
