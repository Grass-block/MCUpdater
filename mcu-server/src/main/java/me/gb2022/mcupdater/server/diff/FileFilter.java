package me.gb2022.mcupdater.server.diff;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import me.gb2022.mcupdater.server.ServerRegistry;
import me.gb2022.simpnet.packet.DeserializedConstructor;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.MemoryConfiguration;

import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.ZipFile;

public interface FileFilter {
    Result filter(String relPath, File handle);

    /**
     * First explicit decision wins; an empty or undecided chain allows the file.
     */
    static boolean allows(List<FileFilter> filters, String relPath, File handle) {
        for (var filter : filters) {
            var result = filter.filter(relPath, handle);
            if (result != Result.NO_OP) {
                return result == Result.ALLOW;
            }
        }
        return true;
    }

    static List<FileFilter> fromConfig(ConfigurationSection config) {
        var filters = new ArrayList<FileFilter>();
        for (Map<?, ?> entry : config.getMapList("filters")) {
            if(!entry.containsKey("type")){
                throw new IllegalArgumentException("Must provide a type!");
            }

            var type = entry.get("type").toString();
            var options = new MemoryConfiguration();
            for (var e:entry.entrySet()){
                options.set(e.getKey().toString(),e.getValue());
            }
            filters.add(ServerRegistry.FILE_FILTER.create(type,options));
        }
        return List.copyOf(filters);
    }

    private static List<String> readPrefixes(ConfigurationSection config) {
        if (!(config.get("paths") instanceof List<?> paths)
                || paths.stream().anyMatch(path -> !(path instanceof String))) {
            throw new IllegalArgumentException("Filter paths must be a list of relative path prefixes");
        }
        return paths.stream().map(String.class::cast).toList();
    }

    private static String normalize(String path) {
        var normalized = path.replace('\\', '/');
        while (normalized.startsWith("/")) {
            normalized = normalized.substring(1);
        }
        return normalized;
    }

    /**
     * Matches literal prefixes, not globs or regular expressions.
     */
    final class Whitelist implements FileFilter {
        private final List<String> prefixes;

        @DeserializedConstructor
        public Whitelist(ConfigurationSection config) {
            this(readPrefixes(config));
        }

        public Whitelist(Collection<String> prefixes) {
            this.prefixes = prefixes.stream().map(FileFilter::normalize).toList();
        }

        @Override
        public Result filter(String relPath, File handle) {
            var path = normalize(relPath);
            return prefixes.stream().anyMatch(path::startsWith) ? Result.ALLOW : Result.NO_OP;
        }
    }

    final class Blacklist implements FileFilter {
        private final List<String> prefixes;

        @DeserializedConstructor
        public Blacklist(ConfigurationSection config) {
            this(readPrefixes(config));
        }

        public Blacklist(Collection<String> prefixes) {
            this.prefixes = prefixes.stream().map(FileFilter::normalize).toList();
        }

        @Override
        public Result filter(String relPath, File handle) {
            var path = normalize(relPath);
            return prefixes.stream().anyMatch(path::startsWith) ? Result.DENY : Result.NO_OP;
        }
    }

    /**
     * Rejects only archives explicitly declaring a server-only environment.
     */
    final class ServerOnlyMods implements FileFilter {

        @DeserializedConstructor
        public ServerOnlyMods(ConfigurationSection config) {
        }

        public ServerOnlyMods() {
            this(new MemoryConfiguration());
        }

        @Override
        public Result filter(String relPath, File handle) {
            if (!handle.isFile() || !handle.getName().toLowerCase(Locale.ROOT).endsWith(".jar")) {
                return Result.NO_OP;
            }
            try (var zip = new ZipFile(handle)) {
                // Fabric metadata takes precedence when both loader descriptors are present.
                var fabric = descriptor(zip, "fabric.mod.json");
                if (fabric != null) {
                    return isServer(fabric, "environment") ? Result.DENY : Result.NO_OP;
                }
                var quilt = descriptor(zip, "quilt.mod.json");
                if (quilt != null && quilt.get("minecraft") instanceof JsonObject minecraft) {
                    return isServer(minecraft, "environment") ? Result.DENY : Result.NO_OP;
                }
                return Result.NO_OP;
            } catch (IOException e) {
                throw new UncheckedIOException("Cannot scan mod archive: " + handle, e);
            } catch (RuntimeException e) {
                throw new IllegalArgumentException("Invalid mod metadata: " + handle, e);
            }
        }

        private static boolean isServer(JsonObject object, String key) {
            var value = object.get(key);
            return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isString()
                    && value.getAsString().equals("server");
        }

        private static JsonObject descriptor(ZipFile zip, String name) throws IOException {
            var entry = zip.getEntry(name);
            if (entry == null) {
                return null;
            }
            try (var reader = new InputStreamReader(zip.getInputStream(entry), StandardCharsets.UTF_8)) {
                return JsonParser.parseReader(reader).getAsJsonObject();
            }
        }
    }

    enum Result {
        ALLOW,
        DENY,
        NO_OP
    }
}
