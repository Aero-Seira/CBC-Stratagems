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
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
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
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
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
        Path file = customFile(server, copyId);
        try {
            writeDefinition(file, copy);
            Set<ResourceLocation> disabled = new LinkedHashSet<>(loadDisabled(server));
            disabled.add(copyId);
            writeDisabled(server, disabled);
            reloadFromDisk(server);
            return ActionResult.success(copyId);
        } catch (IOException | RuntimeException exception) {
            CBCStratagems.LOGGER.error("Failed to copy stratagem {} to {}", sourceId, copyId, exception);
            return ActionResult.failed();
        }
    }

    public static ActionResult setDisabled(MinecraftServer server, ResourceLocation id, boolean disabled) {
        if (getKnownDefinition(id).isEmpty()) {
            return ActionResult.unknown();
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
        ResourceLocation id = definition.id();
        if (overwrite && !isCustom(id)) {
            return ActionResult.notCustom();
        }
        if (!isCustomPath(id)) {
            return ActionResult.failed();
        }

        ResourceLocation resolvedId = id;
        if (!overwrite) {
            // 新建使用用户指定的 id；冲突直接报错而不是自动加后缀，保证 id 可预期、可复用。
            if (datapackDefinitions.containsKey(id) || customDefinitions.containsKey(id) || Files.exists(customFile(server, id))) {
                return ActionResult.failed(List.of(Component.translatable("screen.cbc_stratagems.editor.id_exists", id.toString())));
            }
        }
        StratagemDefinition resolvedDefinition = definition.withId(resolvedId);
        List<Component> errors = StratagemValidator.validateDefinitionMessages(resolvedDefinition);
        if (!errors.isEmpty()) {
            for (Component error : errors) {
                CBCStratagems.LOGGER.error("Refused to save custom stratagem {}: {}", resolvedId, error.getString());
            }
            return ActionResult.failed(errors);
        }

        // 保存前预检指令前缀冲突，拒绝保存而不是写入后被静默禁用。
        List<StratagemDefinition> peers = new ArrayList<>();
        for (StratagemDefinition existing : StratagemRegistry.definitions()) {
            if (!existing.id().equals(resolvedId)) {
                peers.add(existing);
            }
        }
        peers.add(resolvedDefinition);
        List<String> conflicts = StratagemValidator.validatePrefixConflictsByDefinition(peers)
                .getOrDefault(resolvedId, List.of());
        if (!conflicts.isEmpty()) {
            for (String conflict : conflicts) {
                CBCStratagems.LOGGER.error("Refused to save custom stratagem {}: {}", resolvedId, conflict);
            }
            return ActionResult.failed(conflicts.stream().<Component>map(Component::literal).toList());
        }

        try {
            writeDefinition(customFile(server, resolvedId), resolvedDefinition);
            Set<ResourceLocation> disabledIds = new LinkedHashSet<>(loadDisabled(server));
            if (disabled) {
                disabledIds.add(resolvedId);
            } else {
                disabledIds.remove(resolvedId);
            }
            writeDisabled(server, disabledIds);
            reloadFromDisk(server);
            return ActionResult.success(resolvedId);
        } catch (IOException | RuntimeException exception) {
            CBCStratagems.LOGGER.error("Failed to save custom stratagem {}", resolvedId, exception);
            return ActionResult.failed();
        }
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
        disabledDefinitions = Set.copyOf(nextDisabledDefinitions);
        List<StratagemTerminalEntry> catalog = terminalEntries().stream()
                .map(entry -> conflictIds.contains(entry.id())
                        ? new StratagemTerminalEntry(entry.definition(), entry.custom(), true)
                        : entry)
                .toList();
        StratagemRegistry.replaceDefinitions(merged, catalog);
        syncDefinitions(server);
    }

    private static void syncDefinitions(MinecraftServer server) {
        ClientboundStratagemDefinitionsPacket packet = new ClientboundStratagemDefinitionsPacket(StratagemRegistry.summaries());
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
                if (id == null) {
                    continue;
                }
                try (Reader reader = Files.newBufferedReader(file)) {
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
        try (Reader reader = Files.newBufferedReader(file)) {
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
        Files.createDirectories(file.getParent());
        JsonArray array = new JsonArray();
        disabledIds.stream()
                .sorted(ResourceLocation::compareNamespaced)
                .map(ResourceLocation::toString)
                .forEach(array::add);
        try (Writer writer = Files.newBufferedWriter(file)) {
            GSON.toJson(array, writer);
        }
    }

    private static void writeDefinition(Path file, StratagemDefinition definition) throws IOException {
        Files.createDirectories(file.getParent());
        JsonElement json = definition.encode()
                .resultOrPartial(message -> CBCStratagems.LOGGER.error("Failed to encode custom stratagem {}: {}", definition.id(), message))
                .orElseThrow(() -> new IOException("Failed to encode stratagem " + definition.id()));
        try (Writer writer = Files.newBufferedWriter(file)) {
            GSON.toJson(json, writer);
        }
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
        Path relative = directory.relativize(file);
        String path = relative.toString().replace('\\', '/');
        if (!path.endsWith(".json")) {
            return null;
        }
        path = path.substring(0, path.length() - ".json".length());
        return CBCStratagems.id(CUSTOM_PATH_PREFIX + path);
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
        String path = id.getPath().substring(CUSTOM_PATH_PREFIX.length());
        for (String segment : path.split("/")) {
            if (segment.isEmpty() || segment.equals(".") || segment.equals("..")) {
                return false;
            }
        }
        return true;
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
