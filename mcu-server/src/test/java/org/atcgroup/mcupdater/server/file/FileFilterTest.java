package org.atcgroup.mcupdater.server.file;

import me.gb2022.mcupdater.server.diff.FileFilter;
import me.gb2022.mcupdater.server.ServerRegistry;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.*;

class FileFilterTest {
    @TempDir Path temp;

    @Test
    void chainUsesFirstDecisionAndDefaultsToAllow() {
        var allow = new FileFilter.Whitelist(List.of("/mods/"));
        var deny = new FileFilter.Blacklist(List.of("/"));
        assertTrue(FileFilter.allows(List.of(), "x", null));
        assertTrue(FileFilter.allows(List.of(allow), "/config/x", null));
        assertTrue(FileFilter.allows(List.of(allow, deny), "mods\\a.jar", null));
        assertFalse(FileFilter.allows(List.of(deny, allow), "/mods/a.jar", null));
        assertFalse(FileFilter.allows(List.of(allow, deny), "/mods-backup/a.jar", null));
    }

    @Test
    void readsOrderedConfigurationAndRejectsInvalidRules() throws Exception {
        ServerRegistry.init();
        var config = new YamlConfiguration();
        config.loadFromString("filters:\n  - type: blacklist\n    paths: ['/mods/private/']\n  - type: whitelist\n    paths: ['/mods/']\n");
        var filters = FileFilter.fromConfig(config);
        assertEquals(2, filters.size());
        assertTrue(FileFilter.allows(filters, "/mods/a.jar", null));
        assertTrue(FileFilter.allows(filters, "/config/x", null));
        assertFalse(FileFilter.allows(filters, "/mods/private/a.jar", null));
        config.loadFromString("filters:\n  - type: unknown\n    paths: []\n");
        assertThrows(IllegalArgumentException.class, () -> FileFilter.fromConfig(config));
    }

    @Test
    void detectsExplicitServerMetadataAndPreservesOtherMods() throws Exception {
        var filter = new FileFilter.ServerOnlyMods();
        assertEquals(FileFilter.Result.DENY, filter.filter("x", jar("fabric.mod.json", "{\"environment\":\"server\"}")));
        assertEquals(FileFilter.Result.DENY, filter.filter("x", jar("quilt.mod.json", "{\"minecraft\":{\"environment\":\"server\"}}")));
        for (var json : List.of("{}", "{\"environment\":\"*\"}", "{\"environment\":\"client\"}")) {
            assertEquals(FileFilter.Result.NO_OP, filter.filter("x", jar("fabric.mod.json", json)));
        }
        assertEquals(FileFilter.Result.NO_OP, filter.filter("x", jar("META-INF/neoforge.mods.toml", "modLoader=\"javafml\"")));
        assertEquals(FileFilter.Result.NO_OP, filter.filter("x", temp.resolve("missing.jar").toFile()));
    }

    @Test
    void corruptArchivesAndMetadataAbortScan() throws Exception {
        var filter = new FileFilter.ServerOnlyMods();
        var broken = Files.writeString(temp.resolve("broken.jar"), "invalid zip").toFile();
        assertThrows(java.io.UncheckedIOException.class, () -> filter.filter("x", broken));
        var invalid = jar("fabric.mod.json", "invalid json");
        assertThrows(IllegalArgumentException.class, () -> filter.filter("x", invalid));
    }

    private File jar(String entry, String content) throws Exception {
        var file = Files.createTempFile(temp, "mod-", ".jar");
        try (var zip = new ZipOutputStream(Files.newOutputStream(file))) {
            zip.putNextEntry(new ZipEntry(entry));
            zip.write(content.getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        return file.toFile();
    }
}
