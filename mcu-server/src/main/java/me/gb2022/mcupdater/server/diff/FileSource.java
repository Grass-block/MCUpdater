package me.gb2022.mcupdater.server.diff;

import me.gb2022.mcupdater.data.ChannelMetadata;
import me.gb2022.mcupdater.data.TranslatableComponent;

import org.atcgroup.mcupdater.util.Pipeline;
import org.bukkit.configuration.ConfigurationSection;

import java.io.File;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Collectors;

public final class FileSource {
    private final ChannelMetadata meta;
    private final Pipeline<FileFilter> filters = new Pipeline<>();

    private final String path;

    public FileSource(String id, ConfigurationSection config) {
        this.path = config.getString("path");

        var name = new TranslatableComponent(config.getConfigurationSection("name").getValues(false));
        var desc = new TranslatableComponent(config.getConfigurationSection("desc").getValues(false));
        var required = config.getBoolean("required", false);
        this.meta = new ChannelMetadata(id, required, name, desc);

        var configuredFilters = FileFilter.fromConfig(config);
        for (int index = 0; index < configuredFilters.size(); index++) {
            this.filters.addLast(Integer.toString(index), configuredFilters.get(index));
        }
    }

    public String path() {
        return path;
    }

    public String getPath() {
        return path;
    }

    public ChannelMetadata meta() {
        return meta;
    }

    public Set<String> paths() {
        var paths = new HashSet<String>();
        var root = new File(this.path).toPath().toAbsolutePath().normalize();
        var processors = this.filters.list();
        iterate(root.toFile(), file -> {
            var relativePath = "/" + root.relativize(file.toPath().toAbsolutePath().normalize())
                    .toString().replace(File.separatorChar, '/');
            if (FileFilter.allows(processors, relativePath, file)) {
                paths.add(relativePath);
            }
        });
        return paths;
    }

    public Pipeline<FileFilter> getFilterPipeline() {
        return this.filters;
    }

    public File file(String path){
        return new File(this.path + path);
    }

    public Set<File> files() {
        return paths().stream().map(this::file).collect(Collectors.toSet());
    }

    public static void iterate(File folder, Consumer<File> accepter) {
        var f = folder.listFiles();

        if (f == null) {
            return;
        }

        for (var ff : Objects.requireNonNull(f)) {
            if (ff.isDirectory()) {
                iterate(ff, accepter);
                continue;
            }

            accepter.accept(ff);
        }
    }

    public FileSource obfuscate$2471381234781289(){
        return this;
    }
}
