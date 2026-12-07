package com.aeroseira.cbcstratagems.stratagem;

import com.aeroseira.cbcstratagems.CBCStratagems;
import com.aeroseira.cbcstratagems.network.ClientboundOpenStratagemTerminalPacket;
import com.aeroseira.cbcstratagems.network.ClientboundStratagemDefinitionsPacket;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

public final class StratagemCustomManager {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final String ROOT_DIRECTORY = "cbc_stratagems";
    private static final String CUSTOM_DIRECTORY = "stratagems";
    private static final String DISABLED_FILE = "disabled_stratagems.json";
    private static final String CUSTOM_PATH_PREFIX = "custom/";

    private static volatile Map<ResourceLocation, StratagemDefinition> datapackDefinitions = Map.of();
    private static volatile Map<ResourceLocation, StratagemDefinition> customDefinitions = Map.of();
    private static volatile Set<ResourceLocation> disabledDefinitions = Set.of();

    private StratagemCustomManager() {
    }

    public static void replaceDatapackDefinitions(@Nullable MinecraftServer server, Map<ResourceLocation, StratagemDefinition> definitions) {
        datapackDefinitions = Map.copyOf(definitions);
        if (server != null) {
            reloadFromDisk(server);
        } else {
            // 初始资源加载发生在服务器构造期（getCurrentServer() 为 null），此时世界路径不可用：
            // 先只让 datapack 战备生效，自定义战备待 onServerStarted 时合入。
            // 必须在此缓存 datapackDefinitions，否则后续 reloadFromDisk 会把 datapack 战备从注册表抹掉。
            StratagemRegistry.replaceDefinitions(datapackDefinitions);
        }
    }

    /**
     * 服务器启动完成、世界路径可用后调用：从磁盘合入自定义战备与禁用列表。
     */
    public static void onServerStarted(MinecraftServer server) {
        reloadFromDisk(server);
    }

    public static void register() {
        NeoForge.EVENT_BUS.addListener((ServerStartedEvent event) -> onServerStarted(event.getServer()));
    }

    public static Optional<StratagemDefinition> getKnownDefinition(ResourceLocation id) {
        StratagemDefinition custom = customDefinitions.get(id);
        if (custom != null) {
            return Optional.of(custom);
        }
        return Optional.ofNullable(datapackDefinitions.get(id));
    }

    public static boolean isCustom(ResourceLocation id) {
        return customDefinitions.containsKey(id);
    }

    public static boolean isDisabled(ResourceLocation id) {
        return disabledDefinitions.contains(id);
    }

    public static List<StratagemTerminalEntry> terminalEntries() {
        List<StratagemTerminalEntry> entries = new ArrayList<>();
        datapackDefinitions.values().stream()
                .map(definition -> StratagemTerminalEntry.fromDefinition(definition, false, disabledDefinitions.contains(definition.id())))
                .forEach(entries::add);
        customDefinitions.values().stream()
                .map(definition -> StratagemTerminalEntry.fromDefinition(definition, true, disabledDefinitions.contains(definition.id())))
                .forEach(entries::add);
        return entries.stream()
                .sorted((left, right) -> left.id().toString().compareTo(right.id().toString()))
                .toList();
    }

    public static ActionResult copyAsCustom(MinecraftServer server, ResourceLocation sourceId) {
        Optional<StratagemDefinition> source = getKnownDefinition(sourceId);
        if (source.isEmpty()) {
            return ActionResult.unknown();
        }

        ResourceLocation copyId = nextCustomId(server, sourceId);
        StratagemDefinition copy = source.get().withId(copyId);
        return saveCustom(server, copy, true, false);
    }

    public static ActionResult setDisabled(MinecraftServer server, ResourceLocation id, boolean disabled) {
        var definition = getKnownDefinition(id);
        if (definition.isEmpty()) {
            return ActionResult.unknown();
        }

        if (!disabled) {
            var conflict = conflictWith(definition.orElseThrow(), StratagemRegistry.definitions());
            if (conflict.isPresent()) return ActionResult.failed(List.of(conflict.get()));
        }
        try {
            Set<ResourceLocation> disabledIds = new LinkedHashSet<>(loadDisabled(server));
            if (disabled) {
                disabledIds.add(id);
            } else {
                disabledIds.remove(id);
            }
            writeDisabled(server, disabledIds);
            reloadFromDisk(server);
            return ActionResult.success(id);
        } catch (IOException | RuntimeException exception) {
            CBCStratagems.LOGGER.error("Failed to update disabled state for stratagem {}", id, exception);
            return ActionResult.failed();
        }
    }

    public static ActionResult deleteCustom(MinecraftServer server, ResourceLocation id) {
        if (!isCustom(id)) {
            return ActionResult.notCustom();
        }

        try {
            Files.deleteIfExists(customFile(server, id));
            Set<ResourceLocation> disabledIds = new LinkedHashSet<>(loadDisabled(server));
            disabledIds.remove(id);
            writeDisabled(server, disabledIds);
            reloadFromDisk(server);
            return ActionResult.success(id);
        } catch (IOException | RuntimeException exception) {
            CBCStratagems.LOGGER.error("Failed to delete custom stratagem {}", id, exception);
            return ActionResult.failed();
        }
    }

    public static ActionResult saveCustom(MinecraftServer server, StratagemDefinition definition, boolean disabled, boolean overwrite) {
        if (overwrite && !isCustom(definition.id())) return ActionResult.notCustom();
        var result = importCustomBatch(server, List.of(new ImportRequest(definition, disabled, overwrite)));
        return result.failures().isEmpty() ? ActionResult.success(definition.id())
                : ActionResult.failed(result.failures().getFirst().errors());
    }

    public record ImportRequest(StratagemDefinition definition, boolean disabled, boolean overwrite) {}
    public record ImportFailure(ResourceLocation id, List<Component> errors) {}
    public record ImportResult(List<ResourceLocation> importedIds, List<ImportFailure> failures) {
        public int importedCount() { return importedIds.size(); }
        public int failedCount() { return failures.size(); }
    }

    public static ImportResult importCustomBatch(MinecraftServer server, List<ImportRequest> requests) {
        Map<ResourceLocation, StratagemDefinition> active = new LinkedHashMap<>();
        StratagemRegistry.definitions().forEach(definition -> active.put(definition.id(), definition));
        Set<ResourceLocation> disabled = new LinkedHashSet<>(loadDisabled(server));
        List<ResourceLocation> imported = new ArrayList<>();
        List<ImportFailure> failures = new ArrayList<>();
        for (ImportRequest request : requests) {
            var definition = request.definition();
            var id = definition.id();
            try {
                List<Component> errors = checkImport(server, request, active.values());
                if (!errors.isEmpty()) {
                    failures.add(new ImportFailure(id, errors));
                    continue;
                }
                disabled = persistImport(server, request, disabled);
                if (request.disabled()) active.remove(id);
                else active.put(id, definition);
                imported.add(id);
            } catch (IOException | RuntimeException exception) {
                CBCStratagems.LOGGER.error("Failed to import stratagem {}", id, exception);
                failures.add(new ImportFailure(id, List.of(Component.translatable("message.cbc_stratagems.terminal.action_failed"))));
            }
        }
        if (!imported.isEmpty()) reloadFromDisk(server);
        return new ImportResult(List.copyOf(imported), List.copyOf(failures));
    }

    private static Set<ResourceLocation> persistImport(MinecraftServer server, ImportRequest request,
            Set<ResourceLocation> previousFlags) throws IOException {
        ResourceLocation id = request.definition().id();
        Set<ResourceLocation> flags = previousFlags;
        if (request.disabled() != previousFlags.contains(id)) {
            flags = new LinkedHashSet<>(previousFlags);
            if (request.disabled()) flags.add(id);
            else flags.remove(id);
            writeDisabled(server, flags);
        }
        try {
            StratagemTransfer.exportDefinition(customDirectory(server), request.definition());
        } catch (IOException | RuntimeException exception) {
            if (flags != previousFlags) writeDisabled(server, previousFlags);
            throw exception;
        }
        return flags;
    }

    private static List<Component> checkImport(MinecraftServer server, ImportRequest request, Collection<StratagemDefinition> active) {
        var definition = request.definition();
        var id = definition.id();
        boolean fromDatapack = datapackDefinitions.containsKey(id);
        if (!fromDatapack && !isCustomPath(id)) return List.of(Component.translatable("message.cbc_stratagems.terminal.not_custom"));
        if (fromDatapack || !request.overwrite()
                && (customDefinitions.containsKey(id) || Files.exists(customFile(server, id)))) {
            return List.of(Component.translatable("screen.cbc_stratagems.editor.id_exists", id.toString()));
        }
        var errors = StratagemValidator.validateDefinitionMessages(definition);
        if (!errors.isEmpty() || request.disabled()) return errors;
        return conflictWith(definition, active).stream().toList();
    }

    private static Optional<Component> conflictWith(StratagemDefinition definition, Collection<StratagemDefinition> active) {
        return active.stream().filter(other -> !definition.id().equals(other.id()))
                .filter(other -> StratagemValidator.commandsConflict(definition.command(), other.command()))
                .findFirst().map(other -> Component.translatable("screen.cbc_stratagems.editor.command_conflict_with", other.id().toString()));
    }

    public static void refreshTerminal(ServerPlayer player) {
        PacketDistributor.sendToPlayer(player, ClientboundOpenStratagemTerminalPacket.create(player));
    }

    private static void reloadFromDisk(MinecraftServer server) {
        Map<ResourceLocation, StratagemDefinition> nextCustomDefinitions = loadCustomDefinitions(server);
        Set<ResourceLocation> nextDisabledDefinitions = loadDisabled(server);

        Map<ResourceLocation, StratagemDefinition> merged = new LinkedHashMap<>();
        for (Map.Entry<ResourceLocation, StratagemDefinition> entry : datapackDefinitions.entrySet()) {
            if (!nextDisabledDefinitions.contains(entry.getKey())) {
                merged.put(entry.getKey(), entry.getValue());
            }
        }

        Set<ResourceLocation> conflictIds = new LinkedHashSet<>();
        for (Map.Entry<ResourceLocation, StratagemDefinition> entry : nextCustomDefinitions.entrySet()
                .stream()
                .sorted(Map.Entry.comparingByKey(ResourceLocation::compareNamespaced))
                .toList()) {
            if (nextDisabledDefinitions.contains(entry.getKey()) || merged.containsKey(entry.getKey())) {
                continue;
            }
            Map<ResourceLocation, List<String>> commandErrors = StratagemValidator.validatePrefixConflictsByDefinition(
                    Stream.concat(merged.values().stream(), Stream.of(entry.getValue())).toList()
            );
            if (commandErrors.containsKey(entry.getKey())) {
                conflictIds.add(entry.getKey());
                for (String error : commandErrors.get(entry.getKey())) {
                    CBCStratagems.LOGGER.error("Disabled custom stratagem {}: {}", entry.getKey(), error);
                }
                continue;
            }
            merged.put(entry.getKey(), entry.getValue());
        }

        customDefinitions = Map.copyOf(nextCustomDefinitions);
        conflictIds.addAll(nextDisabledDefinitions);
        disabledDefinitions = Set.copyOf(conflictIds);
        StratagemRegistry.replaceDefinitions(merged, terminalEntries());
        syncDefinitions(server);
    }

    private static void syncDefinitions(MinecraftServer server) {
        ClientboundStratagemDefinitionsPacket packet = new ClientboundStratagemDefinitionsPacket(StratagemRegistry.terminalEntries());
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            PacketDistributor.sendToPlayer(player, packet);
        }
    }

    private static Map<ResourceLocation, StratagemDefinition> loadCustomDefinitions(MinecraftServer server) {
        Path directory = customDirectory(server);
        if (!Files.isDirectory(directory)) {
            return Map.of();
        }

        Map<ResourceLocation, StratagemDefinition> loaded = new LinkedHashMap<>();
        try (Stream<Path> paths = Files.walk(directory)) {
            for (Path file : paths.filter(path -> Files.isRegularFile(path) && path.getFileName().toString().endsWith(".json")).toList()) {
                ResourceLocation id = customId(directory, file);
                if (id == null || datapackDefinitions.containsKey(id)) {
                    continue;
                }
                try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                    JsonElement json = JsonParser.parseReader(reader);
                    StratagemDefinition.decode(id, json)
                            .resultOrPartial(message -> CBCStratagems.LOGGER.error("Disabled custom stratagem {}: {}", id, message))
                            .ifPresent(definition -> {
                                List<String> errors = StratagemValidator.validateDefinition(definition);
                                if (errors.isEmpty()) {
                                    loaded.put(id, definition);
                                } else {
                                    for (String error : errors) {
                                        CBCStratagems.LOGGER.error("Disabled custom stratagem {}: {}", id, error);
                                    }
                                }
                            });
                } catch (IOException | RuntimeException exception) {
                    CBCStratagems.LOGGER.error("Disabled custom stratagem {} because it failed to load from {}", id, file, exception);
                }
            }
        } catch (IOException exception) {
            CBCStratagems.LOGGER.error("Failed to read custom stratagem directory {}", directory, exception);
        }
        return loaded;
    }

    private static Set<ResourceLocation> loadDisabled(MinecraftServer server) {
        Path file = disabledFile(server);
        if (!Files.isRegularFile(file)) {
            return Set.of();
        }

        Set<ResourceLocation> ids = new LinkedHashSet<>();
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            JsonElement json = JsonParser.parseReader(reader);
            if (!json.isJsonArray()) {
                CBCStratagems.LOGGER.error("Ignoring disabled stratagem list {} because it is not an array", file);
                return Set.of();
            }
            for (JsonElement element : json.getAsJsonArray()) {
                if (element.isJsonPrimitive()) {
                    ResourceLocation.read(element.getAsString())
                            .resultOrPartial(message -> CBCStratagems.LOGGER.error("Ignoring disabled stratagem id: {}", message))
                            .ifPresent(ids::add);
                }
            }
        } catch (IOException | RuntimeException exception) {
            CBCStratagems.LOGGER.error("Failed to read disabled stratagem list {}", file, exception);
        }
        return ids;
    }

    private static void writeDisabled(MinecraftServer server, Set<ResourceLocation> disabledIds) throws IOException {
        Path file = disabledFile(server);
        JsonArray array = new JsonArray();
        disabledIds.stream()
                .sorted(ResourceLocation::compareNamespaced)
                .map(ResourceLocation::toString)
                .forEach(array::add);
        StratagemTransfer.writeAtomic(file, GSON.toJson(array) + "\n");
    }

    private static ResourceLocation nextCustomId(MinecraftServer server, ResourceLocation sourceId) {
        String path = sourceId.getPath();
        if (path.startsWith(CUSTOM_PATH_PREFIX)) {
            path = path.substring(CUSTOM_PATH_PREFIX.length());
        }
        String basePath = CUSTOM_PATH_PREFIX + path.replace('/', '_');
        if (!basePath.endsWith("_copy") && datapackDefinitions.containsKey(sourceId)) {
            basePath += "_copy";
        }
        ResourceLocation id = CBCStratagems.id(basePath);
        int suffix = 2;
        while (datapackDefinitions.containsKey(id) || customDefinitions.containsKey(id) || Files.exists(customFile(server, id))) {
            id = CBCStratagems.id(basePath + "_" + suffix++);
        }
        return id;
    }

    private static ResourceLocation customId(Path directory, Path file) {
        String path = StratagemTransfer.relativeName(directory, file);
        if (!path.endsWith(".json")) {
            return null;
        }
        path = path.substring(0, path.length() - ".json".length());
        return StratagemTransfer.validPath(path) ? CBCStratagems.id(CUSTOM_PATH_PREFIX + path) : null;
    }

    private static Path customFile(MinecraftServer server, ResourceLocation id) {
        if (!isCustomPath(id)) {
            throw new IllegalArgumentException("Not a valid custom stratagem id: " + id);
        }
        String path = id.getPath().substring(CUSTOM_PATH_PREFIX.length());
        return customDirectory(server).resolve(path + ".json");
    }

    private static boolean isCustomPath(ResourceLocation id) {
        if (!CBCStratagems.MOD_ID.equals(id.getNamespace()) || !id.getPath().startsWith(CUSTOM_PATH_PREFIX)) {
            return false;
        }
        return StratagemTransfer.validPath(id.getPath().substring(CUSTOM_PATH_PREFIX.length()));
    }

    private static Path customDirectory(MinecraftServer server) {
        return rootDirectory(server).resolve(CUSTOM_DIRECTORY);
    }

    private static Path disabledFile(MinecraftServer server) {
        return rootDirectory(server).resolve(DISABLED_FILE);
    }

    private static Path rootDirectory(MinecraftServer server) {
        return server.getWorldPath(LevelResource.ROOT).resolve(ROOT_DIRECTORY);
    }

    public enum ActionStatus {
        SUCCESS,
        UNKNOWN,
        NOT_CUSTOM,
        FAILED
    }

    public record ActionResult(ActionStatus status, Optional<ResourceLocation> id, List<Component> errors) {
        public static ActionResult success(ResourceLocation id) {
            return new ActionResult(ActionStatus.SUCCESS, Optional.of(id), List.of());
        }

        public static ActionResult unknown() {
            return new ActionResult(ActionStatus.UNKNOWN, Optional.empty(), List.of());
        }

        public static ActionResult notCustom() {
            return new ActionResult(ActionStatus.NOT_CUSTOM, Optional.empty(), List.of());
        }

        public static ActionResult failed() {
            return new ActionResult(ActionStatus.FAILED, Optional.empty(), List.of());
        }

        public static ActionResult failed(List<Component> errors) {
            return new ActionResult(ActionStatus.FAILED, Optional.empty(), List.copyOf(errors));
        }
    }
}
