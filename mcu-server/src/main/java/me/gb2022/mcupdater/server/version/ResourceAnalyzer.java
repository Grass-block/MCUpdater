package me.gb2022.mcupdater.server.version;

import com.google.gson.JsonParser;
import me.gb2022.commons.http.HttpMethod;
import me.gb2022.commons.http.HttpRequest;
import me.gb2022.mcupdater.data.VersionAsset;
import me.gb2022.mcupdater.server.MCUpdaterServer;
import me.gb2022.mcupdater.server.ServerRegistry;
import me.gb2022.simpnet.packet.DeserializedConstructor;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.atcgroup.mcupdater.util.Pipeline;
import org.bukkit.configuration.ConfigurationSection;

import java.io.File;
import java.util.*;

public interface ResourceAnalyzer {
    Logger LOGGER = LogManager.getLogger("ResourceAnalyzer");

    void analyze(MCUpdaterServer server, Iterator<FileInfo> files, Set<VersionAsset> assets);

    final class ModrinthResourceAnalyzer implements ResourceAnalyzer {
        private final Map<String, String> urlCache = new HashMap<>();
        private final Set<String> matchExtensions;
        private final String url;

        public ModrinthResourceAnalyzer(ConfigurationSection dom) {
            this.matchExtensions = new HashSet<>(dom.getStringList("detect-ext-name"));
            this.url = dom.getString("base-url");
        }

        static String getExtensionName(File file) {
            var name = file.getName();
            var idx = name.lastIndexOf('.');

            if (idx <= 0) {
                return name;
            }

            return name.substring(idx + 1);
        }

        @Override
        public void analyze(MCUpdaterServer server, Iterator<FileInfo> files, Set<VersionAsset> assets) {
            while (files.hasNext()) {
                var f = files.next();

                if (this.urlCache.containsKey(f.sha1)) {
                    var url = this.urlCache.get(f.sha1);
                    assets.add(new VersionAsset.HttpAsset(f.sha1, url, f.file.length()));
                    files.remove();
                    continue;
                }

                if (!this.matchExtensions.contains(getExtensionName(f.file))) {
                    continue;
                }

                var request = HttpRequest.https(HttpMethod.GET, this.url)
                                         .path("/version_file/")
                                         .path(f.sha1)
                                         .param("algorithm", "sha1")
                                         .header("User-Agent", "org/atcgroup/mcupdater-server")
                                         .browserBehavior(false)
                                         .build();

                var dom = request.request();

                if (dom.isEmpty()) {
                    continue;
                }

                var json = JsonParser.parseString(dom).getAsJsonObject();

                if (!json.has("name")) {
                    continue;
                }

                var name = json.get("name").getAsString();
                var version = json.get("version_number").getAsString();

                LOGGER.info("detected modrinth Artifact: {}@{}", name, version);

                var fileSect = json.getAsJsonArray("files").get(0).getAsJsonObject();
                var url = fileSect.get("url").getAsString();
                var size = fileSect.get("size").getAsLong();

                this.urlCache.put(f.sha1, url);
                assets.add(new VersionAsset.HttpAsset(f.sha1, url, size));
                files.remove();
            }
        }
    }

    final class DefaultResourceAnalyzer implements ResourceAnalyzer {
        @DeserializedConstructor
        public DefaultResourceAnalyzer(ConfigurationSection config) {
        }

        @Override
        public void analyze(MCUpdaterServer server, Iterator<FileInfo> files, Set<VersionAsset> assets) {
            int counter = 0;
            while (files.hasNext()) {
                var f = files.next();
                assets.add(new VersionAsset.RTPAsset(f.sha1));
                server.storage().registerResource(f.file);
                files.remove();
                counter++;
            }

            LOGGER.info("Packed {} resources to default storage.", counter);
        }
    }

    static void create(Pipeline<ResourceAnalyzer> pipeline, ConfigurationSection config) {
        var ids = config.getStringList("order");

        for (var id : ids) {
            var dom = config.getConfigurationSection(id);
            pipeline.addLast(id, ServerRegistry.RESOURCE_ANALYZER.create(id, dom));
        }

        LOGGER.info("Activated {} resource handlers: {}", ids.size(), ids);
    }

    record FileInfo(File file, String sha1) {
    }
}
