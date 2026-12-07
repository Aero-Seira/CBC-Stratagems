package com.aeroseira.cbcstratagems.stratagem;

import com.aeroseira.cbcstratagems.CBCStratagems;
import com.aeroseira.cbcstratagems.network.ClientboundStratagemDefinitionsPacket;
import com.google.gson.Gson;
import com.google.gson.JsonElement;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimpleJsonResourceReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.AddReloadListenerEvent;
import net.neoforged.neoforge.event.OnDatapackSyncEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

public final class StratagemReloadListener extends SimpleJsonResourceReloadListener {
    private static final Gson GSON = new Gson();
    private static final String DIRECTORY = CBCStratagems.MOD_ID + "/stratagems";

    public StratagemReloadListener() {
        super(GSON, DIRECTORY);
    }

    public static void register() {
        // Validate capacities after CBC applies this reload's munition properties.
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, StratagemReloadListener::addReloadListener);
        NeoForge.EVENT_BUS.addListener(StratagemReloadListener::onDatapackSync);
    }

    private static void addReloadListener(AddReloadListenerEvent event) {
        event.addListener(new StratagemReloadListener());
    }

    private static void onDatapackSync(OnDatapackSyncEvent event) {
        ClientboundStratagemDefinitionsPacket payload = new ClientboundStratagemDefinitionsPacket(StratagemRegistry.terminalEntries());
        event.getRelevantPlayers().forEach(player -> PacketDistributor.sendToPlayer(player, payload));
    }

    @Override
    protected void apply(Map<ResourceLocation, JsonElement> jsonById, ResourceManager resourceManager, ProfilerFiller profiler) {
        Map<ResourceLocation, StratagemDefinition> loaded = new LinkedHashMap<>();

        for (Map.Entry<ResourceLocation, JsonElement> entry : jsonById.entrySet()) {
            ResourceLocation id = entry.getKey();
            try {
                StratagemDefinition.decode(id, entry.getValue())
                        .resultOrPartial(message -> CBCStratagems.LOGGER.error("Disabled stratagem {}: {}", id, message))
                        .ifPresent(definition -> {
                            List<String> definitionErrors = StratagemValidator.validateDefinition(definition);
                            if (definitionErrors.isEmpty()) {
                                loaded.put(id, definition);
                            } else {
                                for (String error : definitionErrors) {
                                    CBCStratagems.LOGGER.error("Disabled stratagem {}: {}", id, error);
                                }
                            }
                        });
            } catch (RuntimeException exception) {
                CBCStratagems.LOGGER.error("Disabled stratagem {} because it threw during parsing or validation", id, exception);
            }
        }

        Map<ResourceLocation, List<String>> commandErrors = StratagemValidator.validatePrefixConflictsByDefinition(loaded.values());
        Map<ResourceLocation, StratagemDefinition> filteredLoaded = loaded;
        if (!commandErrors.isEmpty()) {
            Set<ResourceLocation> disabledIds = commandErrors.keySet();
            for (Map.Entry<ResourceLocation, List<String>> entry : commandErrors.entrySet()) {
                for (String error : entry.getValue()) {
                    CBCStratagems.LOGGER.error("Disabled stratagem {}: {}", entry.getKey(), error);
                }
            }
            filteredLoaded = loaded.entrySet()
                    .stream()
                    .filter(entry -> !disabledIds.contains(entry.getKey()))
                    .collect(Collectors.toMap(
                            Map.Entry::getKey,
                            Map.Entry::getValue,
                            (left, right) -> left,
                            LinkedHashMap::new
                    ));
        }

        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        StratagemCustomManager.replaceDatapackDefinitions(server, filteredLoaded);
        CBCStratagems.LOGGER.info("Loaded {} stratagem definitions", StratagemRegistry.definitions().size());
    }
}
