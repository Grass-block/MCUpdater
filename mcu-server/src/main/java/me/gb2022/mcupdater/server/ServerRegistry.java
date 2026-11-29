package me.gb2022.mcupdater.server;

import me.gb2022.mcupdater.server.diff.FileFilter;
import me.gb2022.mcupdater.server.version.ResourceAnalyzer;
import me.gb2022.mcupdater.server.version.StorageAppender;
import org.bukkit.configuration.ConfigurationSection;

import java.lang.reflect.Constructor;
import java.util.HashMap;
import java.util.Map;

public interface ServerRegistry {
    Registry<FileFilter> FILE_FILTER = Registry.of(Registry.cons(ConfigurationSection.class));
    Registry<ResourceAnalyzer> RESOURCE_ANALYZER = new Registry<>(Registry.cons(ConfigurationSection.class));
    Registry<StorageAppender> STORAGE_APPENDER = new Registry<>(Registry.cons(ConfigurationSection.class));

    static void init() {
        FILE_FILTER.register("whitelist", FileFilter.Whitelist.class);
        FILE_FILTER.register("blacklist", FileFilter.Blacklist.class);
        FILE_FILTER.register("server-only-mod-filter", FileFilter.ServerOnlyMods.class);

        RESOURCE_ANALYZER.register("modrinth", ResourceAnalyzer.ModrinthResourceAnalyzer.class);
        RESOURCE_ANALYZER.register("fallback", ResourceAnalyzer.DefaultResourceAnalyzer.class);

        STORAGE_APPENDER.register("s3-cdn", StorageAppender.S3_CDNAppender.class);
        STORAGE_APPENDER.register("mcu-cdn", StorageAppender.MCU_CDNAppender.class);
    }

    final class Registry<I> {
        private final Map<String, Class<? extends I>> map = new HashMap<>();
        private final ConstructorProvider<I> generator;


        public Registry(ConstructorProvider<I> generator) {
            this.generator = generator;
        }

        @SuppressWarnings({"rawtypes", "unchecked"})
        public static <K> Registry<K> of(ConstructorProvider<?> generator) {
            return new Registry(generator);
        }

        public void register(String id, Class<? extends I> clazz) {
            this.map.put(id, clazz);
        }

        public I create(String id, Object... params) {
            if (!this.map.containsKey(id)) {
                throw new IllegalArgumentException("No such id: " + id);
            }

            try {
                return this.generator.getConstructor(this.map.get(id)).newInstance(params);
            } catch (Throwable e) {
                throw new RuntimeException(e);
            }
        }

        static <I> ConstructorProvider<I> cons(Class<?>... paramTypes) {
            return clazz -> clazz.getConstructor(paramTypes);
        }


        public interface ConstructorProvider<I> {
            Constructor<? extends I> getConstructor(Class<? extends I> clazz) throws Throwable;
        }
    }
}
