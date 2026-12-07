package com.aeroseira.cbcstratagems.client;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.aeroseira.cbcstratagems.player.PlayerStratagemCooldown;
import com.aeroseira.cbcstratagems.registry.ModConfigs;
import com.aeroseira.cbcstratagems.stratagem.StratagemCommand;
import com.aeroseira.cbcstratagems.stratagem.StratagemDefinitionSummary;
import com.aeroseira.cbcstratagems.stratagem.StratagemFirePlan;
import com.aeroseira.cbcstratagems.stratagem.StratagemTerminalEntry;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import net.minecraft.SharedConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.config.ConfigTracker;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.fml.loading.LoadingModList;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CreativePlayerStateTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        LoadingModList.of(List.of(), List.of(), List.of(), List.of(), Map.of());
        Bootstrap.bootStrap();
    }

    @Test
    void configFlagsAreIndependentAndDebugAppliesToBothModes(@TempDir Path gameDir) {
        FMLPaths.loadAbsolutePaths(gameDir);
        var tracker = new ConfigTracker();
        var container = mock(ModContainer.class);
        when(container.getModId()).thenReturn("cbc_stratagems");
        tracker.registerConfig(ModConfig.Type.SERVER, ModConfigs.SERVER_SPEC, container);
        tracker.loadDefaultServerConfigs();
        try {
            for (boolean debug : List.of(false, true)) {
                ModConfigs.NO_COOLDOWN.set(debug);
                for (boolean noCooldown : List.of(false, true)) {
                    ModConfigs.CREATIVE_NO_COOLDOWN.set(noCooldown);
                    for (boolean unlock : List.of(false, true)) {
                        ModConfigs.CREATIVE_ALL_UNLOCKED.set(unlock);
                        assertEquals(debug, ModConfigs.hasNoCooldown(false));
                        assertFalse(ModConfigs.hasAllUnlocked(false));
                        assertEquals(debug || noCooldown, ModConfigs.hasNoCooldown(true));
                        assertEquals(unlock, ModConfigs.hasAllUnlocked(true));
                    }
                }
            }
        } finally {
            ModConfigs.SERVER_SPEC.acceptConfig(null);
        }
    }

    @Test
    void activeCatalogAndCooldownsFollowPlayerPacketsAndDefinitionReloads() {
        var first = summary("a");
        var second = summary("b");
        var earned = List.of(second.id());
        var deadlines = List.of(new PlayerStratagemCooldown(second.id(), 900));
        try {
            StratagemClientState.replaceDefinitions(List.of(second));
            StratagemClientState.replacePlayerData(earned, deadlines, true, true);
            StratagemClientState.replaceDefinitions(List.of(second, first));
            assertEquals(List.of(first, second), StratagemClientState.unlockedDefinitions());
            assertTrue(StratagemClientState.isUnlocked(first.id()));
            assertEquals(0, StratagemClientState.cooldownEnd(second.id()));
            assertTrue(StratagemClientState.cooldowns().isEmpty());

            StratagemClientState.replaceCatalog(List.of(new StratagemTerminalEntry(first, true, false),
                    new StratagemTerminalEntry(second, false, true)));
            assertFalse(StratagemClientState.isUnlocked(second.id()));
            StratagemClientState.replaceDefinitions(List.of(second, first));
            StratagemClientState.replacePlayerData(earned, deadlines, false, false);
            assertEquals(List.of(second), StratagemClientState.unlockedDefinitions());
            assertFalse(StratagemClientState.isUnlocked(first.id()));
            assertEquals(900, StratagemClientState.cooldownEnd(second.id()));
        } finally {
            StratagemClientState.clearPlayerData();
        }
    }

    @Test
    void definitionBroadcastRefreshesAnOpenTerminal() {
        var minecraft = mock(Minecraft.class);
        try (var client = mockStatic(Minecraft.class); var screens = mockConstruction(StratagemTerminalScreen.class)) {
            client.when(Minecraft::getInstance).thenReturn(minecraft);
            var original = StratagemTerminalEntry.builtin(summary("existing"));
            StratagemClientState.openTerminal(List.of(original), true);
            var terminal = screens.constructed().getFirst();
            minecraft.screen = terminal;
            var added = new StratagemTerminalEntry(summary("imported"), true, false);
            var catalog = List.of(original, added);
            StratagemClientState.replaceCatalog(catalog);
            assertEquals(catalog, StratagemClientState.lastTerminalEntries().orElseThrow());
            verify(terminal).replaceEntries(catalog);
        } finally {
            StratagemClientState.clearPlayerData();
        }
    }

    private static StratagemDefinitionSummary summary(String path) {
        var id = ResourceLocation.fromNamespaceAndPath("test", path);
        return new StratagemDefinitionSummary(id, Component.literal(path), id, List.of(StratagemCommand.UP),
                0, 0, StratagemFirePlan.empty());
    }
}
