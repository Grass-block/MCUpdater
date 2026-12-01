package me.gb2022.mcupdater.server.version;

import com.google.gson.JsonParser;
import me.gb2022.commons.file.FilePath;
import me.gb2022.mcupdater.UpdateHeader;
import me.gb2022.mcupdater.data.CompiledVersionData;
import me.gb2022.mcupdater.data.VersionAsset;
import me.gb2022.mcupdater.server.MCUpdaterServer;
import me.gb2022.mcupdater.server.diff.FileSource;
import me.gb2022.mcupdater.server.diff.FileTreeSnapshot;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.atcgroup.mcupdater.util.FileDigest;
import org.atcgroup.mcupdater.util.Pipeline;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.stream.Collectors;

public final class VersionManager {
    public static final Logger LOGGER = LogManager.getLogger("VersionManager");

    private final Map<String, Map<String, VersionInfo>> versions = new HashMap<>();
    private final Map<String, FileSource> sources = new HashMap<>();
    private final Pipeline<ResourceAnalyzer> resourceHandlerPipeline = new Pipeline<>();
    private final Pipeline<StorageAppender> storageAppenderPipeline = new Pipeline<>();
    private final MCUpdaterServer server;

    public VersionManager(MCUpdaterServer server) {
        this.server = server;
    }

    public void init() {
        var config = this.server.config();

        ResourceAnalyzer.create(this.resourceHandlerPipeline, config.getConfigurationSection("resource-analyzer"));
        StorageAppender.create(this.storageAppenderPipeline, config.getConfigurationSection("storage-appender"));

        var section = config.getConfigurationSection("source");

        if (section == null) {
            LOGGER.warn("No sources configured, please check out documentation.");
            return;
        }

        var ids = section.getKeys(false);
        for (var s : ids) {
            var source = new FileSource(s, section.getConfigurationSection(s));
            this.sources.put(s, source);
            LOGGER.info("Registered file source '{}' (required: {})", s, source.meta().isEnforced());
        }

        LOGGER.info("Loaded {} sources.", ids.size());

        loadVersions();
    }

    private void loadVersions() {
        this.versions.clear();

        for (var channelId : this.sources.keySet()) {
            var list = getVersionsByChannel(channelId);
            var folder = FilePath.RUNTIME.append("version").append(channelId).file();
            var recordFiles = folder.listFiles();

            if (recordFiles == null) {
                LOGGER.info("No version record found for source {}, creating initial version.", channelId);
                buildVersion(channelId, "[initial]");
                continue;
            }

            list.clear();

            for (var f : recordFiles) {
                if (!f.getName().endsWith(".json") || f.isDirectory()) {
                    continue;
                }

                try (var in = new FileInputStream(f); var r = new InputStreamReader(in)) {
                    var version = VersionInfo.fromJson(JsonParser.parseReader(r).getAsJsonObject());
                    this.getVersionsByChannel(channelId).put(version.getVersion(), version);
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            }

            LOGGER.info("File source '{}' has loaded {} versions.", channelId, list.size());

            if (getVersionsByChannel(channelId).containsKey("__install")) {
                continue;
            }

            LOGGER.info("Generating default install version for '{}'...", channelId);

            registerVersion(buildInstallVersion(channelId));
        }
    }


    //======================================================
    // Version create
    //======================================================
    public VersionInfo buildVersion(String sourceId, String versionId) {
        if (!this.sources.containsKey(sourceId)) {
            LOGGER.error("Selected source '{}' does not exist!", sourceId);
            return null;
        }

        var source = this.sources.get(sourceId);
        var paths = source
                .obfuscate$2471381234781289()
                .obfuscate$2471381234781289()
                .obfuscate$2471381234781289()
                .paths();

        var snapshot = FileTreeSnapshot.capture(source.getPath(), paths);
        var snapthotFile = FilePath.RUNTIME.append("diff").append(sourceId + ".snapshot").file();
        var previous = FileTreeSnapshot.load(snapthotFile);

        var added = snapshot.getAdded(previous);
        var updated = snapshot.getModified(previous);
        var deleted = snapshot.getDeleted(previous);

        var version = new VersionInfo(sourceId, versionId, System.currentTimeMillis());
        var resources = new HashSet<ResourceAnalyzer.FileInfo>();

        for (var d : deleted) {
            version.getDelete().add(d);

            LOGGER.info(" [D] {}", d);
        }

        for (var p : added) {
            var file = source.file(p);
            var sha = HexFormat.of().formatHex(FileDigest.calculateSHA1(file)).toLowerCase();

            version.getUpdate().put(p, sha);
            resources.add(new ResourceAnalyzer.FileInfo(file, sha));

            LOGGER.info(" [A] {}", p);
        }

        for (var p : updated) {
            var file = source.file(p);
            var sha1 = HexFormat.of().formatHex(FileDigest.calculateSHA1(file)).toLowerCase();

            version.getUpdate().put(p, sha1);
            resources.add(new ResourceAnalyzer.FileInfo(file, sha1));

            LOGGER.info(" [U] {}", p);
        }

        analyzeVersionFiles(version, resources);
        if(!registerVersion(version)){
            LOGGER.error("Failed to register version, aborting.");
            return null;
        }

        snapshot.save(snapthotFile);

        return version;
    }

    private boolean registerVersion(VersionInfo version) {
        try {
            var folder = FilePath.RUNTIME.append("version").append(version.getChannel());
            var file = folder.append(version.getVersion() + ".json").file();

            if (file.getParentFile().mkdirs()) {
                LOGGER.info("Version directory '{}' created.", file.getParentFile().getAbsolutePath());
            }
            if (file.createNewFile()) {
                LOGGER.warn("Created file '{}'", file.getName());
            }

            try (var o = new FileOutputStream(file)) {
                o.write(version.toJson().toString().getBytes(StandardCharsets.UTF_8));
            }
            if (Objects.equals(version.getVersion(), "__install")) {
                this.getVersionsByChannel(version.getChannel()).put(version.getVersion(), version);
                return true;
            }
        } catch (Exception e) {
            throw new RuntimeException(e);
        }

        LOGGER.info("Update/Creating default install version...");

        if (!this.registerVersion(buildInstallVersion(version.getChannel()))) {
            LOGGER.error("Failed to update/register default install version.");
            return false;
        }
        this.createVersionLog(version.getChannel(), version.getVersion());
        this.getVersionsByChannel(version.getChannel()).put(version.getVersion(), version);

        return true;
    }

    private void createVersionLog(String channelId, String version) {
        try {
            var folder = FilePath.RUNTIME.append("version-log");
            var file = folder.append(channelId + "_" + version + ".txt").file();

            if (file.getParentFile().mkdirs()) {
                LOGGER.info("VersionLog directory '{}' created.", file.getParentFile().getAbsolutePath());
            }
            if (file.createNewFile()) {
                LOGGER.info("Created log file '{}'", file.getName());
            }

            LOGGER.info("Version '{} - {}' created successfully, write changelogs in '{}'.", version, channelId, file.getAbsolutePath());
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    private void analyzeVersionFiles(VersionInfo version, Set<ResourceAnalyzer.FileInfo> resources) {
        var result = new HashSet<VersionAsset>();

        for (var handler : this.resourceHandlerPipeline.list()) {
            handler.analyze(this.server, resources.iterator(), result);
        }

        LOGGER.info("{} resources analyzed and included.", result.size());

        for (var a : result) {
            version.getAssets().put(a.getResourceKey(), a);
        }
    }

    private VersionInfo buildInstallVersion(String channel) {
        var paths = this.sources.get(channel).paths();
        var resources = new HashSet<ResourceAnalyzer.FileInfo>();
        var time = System.currentTimeMillis();
        var version = new VersionInfo(channel, "__install", time);

        for (var path : paths) {
            var file = this.sources.get(channel).file(path);
            var sha1 = HexFormat.of().formatHex(FileDigest.calculateSHA1(file)).toLowerCase();

            version.getUpdate().put(path, sha1);
            resources.add(new ResourceAnalyzer.FileInfo(file, sha1));
        }

        analyzeVersionFiles(version, resources);

        return version;
    }


    //======================================================
    // Version query
    //======================================================
    public Map<String, VersionInfo> getVersionsByChannel(String channel) {
        return this.versions.computeIfAbsent(channel, k -> new HashMap<>());
    }

    private List<VersionInfo> sorted(String channel) {
        return getVersionsByChannel(channel).values()
                                            .stream()
                                            .filter((v) -> !Objects.equals(v.getVersion(), "__install"))
                                            .sorted(Comparator.comparingLong(VersionInfo::getTimestamp))
                                            .collect(Collectors.toList());
    }

    private List<VersionInfo> from(String channel, long timestamp) {
        var data = sorted(channel);
        var install = createInstallVersionToHead(channel);
        var container = new ArrayList<VersionInfo>();

        if(install==null){
            return container;
        }

        if (data.isEmpty()) {
            if (timestamp < install.getTimestamp()) {
                container.add(install);
                return container;
            }

            return container;
        }

        if (data.getFirst().getTimestamp() > timestamp) {
            container.add(install);
            return container;
        }

        data.removeIf((v) -> v.getTimestamp() <= timestamp);

        if (data.isEmpty()) {
            return container;
        }

        container.addAll(data);

        return container;
    }

    private VersionInfo createInstallVersionToHead(String channel) {
        var data = sorted(channel);
        var latest = (VersionInfo) null;

        if (!data.isEmpty()) {
            latest = data.getLast();
        }

        if (latest == null) {
            LOGGER.error("No HEAD version for requested channel '{}'! THIS SHOULD NEVER HAPPEN!!", channel);
            return null;
        }

        var install = getVersionsByChannel(channel).get("__install");

        return new VersionInfo(latest.getChannel(),
                latest.getVersion(),
                latest.getTimestamp(),
                install.getAssets(),
                install.getExtract(),
                install.getUpdate(),
                install.getDelete()
        );
    }


    //======================================================
    // Header compiling
    //======================================================
    public UpdateHeader compile(Map<String, Long> currentVersions) {
        var result = new UpdateHeader();

        for (var cv : currentVersions.entrySet()) {
            var versions = from(cv.getKey(), cv.getValue());
            var composed = composeVersionData(versions);

            if (composed != null) {
                result.addVersionData(composed);
            }

            for (var v : versions) {
                result.getAssets().putAll(v.getAssets());
                result.getExtract().addAll(v.getExtract());
                // Later versions determine the final operation for each path.
                for (var path : v.getDelete()) {
                    result.getUpdate().remove(path);
                    result.getDelete().add(path);
                }
                result.getDelete().removeAll(v.getUpdate().keySet());
                result.getUpdate().putAll(v.getUpdate());
            }
        }

        for (var handler : this.storageAppenderPipeline.list()) {
            handler.handle(this.server, result);
        }

        return result;
    }

    private CompiledVersionData composeVersionData(List<VersionInfo> versions) {
        versions.sort(Comparator.comparingLong(VersionInfo::getTimestamp));

        if (versions.isEmpty()) {
            return null;
        }

        var latest = versions.getLast();


        var channel = latest.getChannel();
        var channelName = this.sources.get(channel).meta().getName();
        var headTimeStamp = latest.getTimestamp();

        var result = new CompiledVersionData(channel, channelName, headTimeStamp);

        for (var version : versions) {
            result.addElapsedUpdateLog(version.getVersion(), getVersionLog(channel, version.getVersion()));
        }

        return result;
    }

    public String getVersionLog(String channel, String version) {
        var file = FilePath.RUNTIME.append("version-log").append(channel + "_" + version + ".txt").file();

        if (!file.exists() || file.length() == 0) {
            return "暂无更新信息 :(";
        }

        try (var in = new FileInputStream(file)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }



    public Map<String, FileSource> getSources() {
        return sources;
    }

    public Pipeline<ResourceAnalyzer> getResourceHandlerPipeline() {
        return resourceHandlerPipeline;
    }

    public Pipeline<StorageAppender> getStorageAppenderPipeline() {
        return storageAppenderPipeline;
    }
}
