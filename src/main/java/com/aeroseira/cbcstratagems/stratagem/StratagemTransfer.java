package com.aeroseira.cbcstratagems.stratagem;

import com.aeroseira.cbcstratagems.CBCStratagems;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParser;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import java.io.IOException;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

public final class StratagemTransfer {
    public static final int MAX_BYTES = 256 * 1024;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    private StratagemTransfer() {}

    public record Parsed(Optional<StratagemDefinition> definition, List<Component> errors) {
        public static Parsed error(Component reason) {
            return new Parsed(Optional.empty(), List.of(reason));
        }
    }

    public static String encode(StratagemDefinition definition) {
        return GSON.toJson(definition.encode().getOrThrow()) + "\n";
    }

    public static Parsed parseJson(String json, ResourceLocation id) {
        if (json.length() > MAX_BYTES || json.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES) {
            return Parsed.error(Component.translatable("message.cbc_stratagems.import.too_large", MAX_BYTES / 1024));
        }
        try (var reader = new JsonReader(new StringReader(json))) {
            // parseString accepts Gson's lenient extensions. Require JSON syntax before decoding.
            reader.skipValue();
            if (reader.peek() != JsonToken.END_DOCUMENT) throw new IOException("Unexpected content after JSON");
            var definition = StratagemDefinition.decode(id, JsonParser.parseString(json)).getOrThrow();
            var errors = StratagemValidator.validateDefinitionMessages(definition);
            return new Parsed(errors.isEmpty() ? Optional.of(definition) : Optional.empty(), List.copyOf(errors));
        } catch (IOException | RuntimeException exception) {
            String reason = String.valueOf(exception.getMessage());
            return Parsed.error(Component.translatable("message.cbc_stratagems.import.invalid_json",
                    reason.length() > 512 ? reason.substring(0, 512) + "…" : reason));
        }
    }

    public static boolean validPath(String path) {
        if (!ResourceLocation.isValidPath(path)) return false;
        for (String part : path.split("/", -1)) {
            if (part.isEmpty() || part.equals(".") || part.equals("..")) return false;
        }
        return true;
    }

    public static String filename(ResourceLocation id) {
        String path = id.getPath();
        if (!CBCStratagems.MOD_ID.equals(id.getNamespace())) path = id.getNamespace() + "/" + path;
        else if (path.startsWith("custom/")) path = path.substring(7);
        if (!validPath(path)) throw new IllegalArgumentException("Invalid export path: " + id);
        return path + ".json";
    }

    public static ResourceLocation customId(String filename) {
        if (!filename.endsWith(".json")) throw new IllegalArgumentException("Expected .json: " + filename);
        String path = filename.substring(0, filename.length() - 5);
        if (!validPath(path)) throw new IllegalArgumentException("Invalid stratagem path: " + path);
        return CBCStratagems.id("custom/" + path);
    }

    public static String relativeName(Path directory, Path file) {
        return directory.relativize(file).toString().replace(file.getFileSystem().getSeparator(), "/");
    }

    private static Path checkedFile(Path directory, String relative) throws IOException {
        customId(relative);
        Path file = directory.resolve(relative);
        Path base = directory.toAbsolutePath();
        for (Path p = file.toAbsolutePath(); !p.equals(base); p = p.getParent()) {
            if (Files.isSymbolicLink(p)) throw new IOException("Symbolic link: " + p);
        }
        if (Files.isSymbolicLink(directory)) throw new IOException("Symbolic link: " + directory);
        return file;
    }

    public static String readJson(Path directory, Path file) throws IOException {
        Path checked = checkedFile(directory, relativeName(directory, file));
        try (var input = Files.newInputStream(checked, LinkOption.NOFOLLOW_LINKS)) {
            byte[] bytes = input.readNBytes(MAX_BYTES + 1);
            if (bytes.length > MAX_BYTES) throw new IOException("JSON exceeds " + MAX_BYTES / 1024 + " KiB");
            return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
        }
    }

    public static Path exportDefinition(Path directory, StratagemDefinition definition) throws IOException {
        Path file = checkedFile(directory, filename(definition.id()));
        String json = encode(definition);
        if (json.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES) throw new IOException("JSON exceeds 256 KiB");
        writeAtomic(file.toAbsolutePath(), json);
        return file;
    }

    static void writeAtomic(Path file, String json) throws IOException {
        Files.createDirectories(file.getParent());
        Path temp = Files.createTempFile(file.getParent(), ".stratagem-", ".tmp");
        try {
            Files.writeString(temp, json, StandardCharsets.UTF_8);
            try {
                Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException exception) {
                Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    public static List<Path> exportAllCustom(Path directory, List<StratagemTerminalEntry> entries) throws IOException {
        List<Path> paths = new ArrayList<>();
        for (var entry : entries.stream().filter(StratagemTerminalEntry::custom)
                .sorted(Comparator.comparing(e -> e.id().toString())).toList()) {
            paths.add(exportDefinition(directory, entry.definition().definition()));
        }
        return List.copyOf(paths);
    }

    public static List<Path> listJsonFiles(Path directory) throws IOException {
        if (Files.notExists(directory)) return List.of();
        try (var paths = Files.walk(directory)) {
            return paths.filter(p -> Files.isRegularFile(p, LinkOption.NOFOLLOW_LINKS))
                    .filter(p -> p.getFileName().toString().endsWith(".json"))
                    .sorted(Comparator.comparing(p -> relativeName(directory, p))).toList();
        } catch (UncheckedIOException exception) {
            throw exception.getCause();
        }
    }
}
