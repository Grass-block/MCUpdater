package me.gb2022.mcupdater.server.version;

import me.gb2022.mcupdater.server.diff.FileSource;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class VersionManagerTest {
    private VersionManager manager() {
        var manager = new VersionManager(null);
        var config = new YamlConfiguration();
        config.set("path", ".");
        config.createSection("name", Map.of("en_us", "Test"));
        config.createSection("desc", Map.of("en_us", "Test"));
        manager.getSources().put("test", new FileSource("test", config));
        add(manager, "[initial]", 1);
        add(manager, "__install", 4);
        return manager;
    }

    private VersionInfo add(VersionManager manager, String id, long timestamp) {
        var version = new VersionInfo("test", id, timestamp);
        manager.getVersionsByChannel("test").put(id, version);
        return version;
    }

    @Test
    void laterDeletionCancelsEarlierUpdate() {
        var manager = manager();
        add(manager, "v2", 2).getUpdate().put("/a.jar", "old");
        add(manager, "v3", 3).getDelete().add("/a.jar");

        var header = manager.compile(Map.of("test", 1L));

        assertEquals(Set.of("/a.jar"), header.getDelete());
        assertTrue(header.getUpdate().isEmpty());
        assertEquals(3L, header.getVersions().iterator().next().getHeadTimeStamp());
    }

    @Test
    void laterRecreationCancelsEarlierDeletion() {
        var manager = manager();
        add(manager, "v2", 2).getDelete().add("/a.jar");
        add(manager, "v3", 3).getUpdate().put("/a.jar", "new");

        var header = manager.compile(Map.of("test", 1L));

        assertTrue(header.getDelete().isEmpty());
        assertEquals(Map.of("/a.jar", "new"), header.getUpdate());
    }

    @Test
    void latestUpdateWinsWithoutDroppingUnrelatedPaths() {
        var manager = manager();
        var first = add(manager, "v2", 2);
        first.getUpdate().put("/a.jar", "old");
        first.getUpdate().put("/config.json", "config");
        first.getDelete().add("/obsolete.jar");
        add(manager, "v3", 3).getUpdate().put("/a.jar", "new");

        var header = manager.compile(Map.of("test", 1L));

        assertEquals(Map.of("/a.jar", "new", "/config.json", "config"), header.getUpdate());
        assertEquals(Set.of("/obsolete.jar"), header.getDelete());
    }
}
