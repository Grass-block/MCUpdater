package me.gb2022.mcupdater.server.diff;

import me.gb2022.commons.nbt.NBT;
import me.gb2022.commons.nbt.NBTTagCompound;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class FileTreeSnapshotTest {
    @TempDir
    Path directory;

    private FileState state(long modified, long size) {
        return new FileState(modified, size, "ab".repeat(64));
    }

    @Test
    void roundTripPreservesStatesAndDiffs() {
        var file = directory.resolve("nested/source.snapshot").toFile();
        var unchanged = state(1234567890123L, 1L << 34);
        var original = new FileTreeSnapshot(Map.of("配置/设置.json", unchanged, "deleted", state(1, 2)));
        original.save(file);
        var loaded = FileTreeSnapshot.load(file);
        assertEquals(original.paths(), loaded.paths());
        for (var path : original.paths()) {
            assertTrue(FileState.compare(original.getState(path), loaded.getState(path)));
        }
        var next = new FileTreeSnapshot(Map.of("配置/设置.json", state(2, 3), "added", state(4, 5)));
        assertEquals(Set.of("added"), next.getAdded(loaded));
        assertEquals(Set.of("deleted"), next.getDeleted(loaded));
        assertEquals(Set.of("配置/设置.json"), next.getModified(loaded));
        next.save(file);
        assertEquals(next.paths(), FileTreeSnapshot.load(file).paths());
        new FileTreeSnapshot(Map.of()).save(file);
        assertTrue(FileTreeSnapshot.load(file).paths().isEmpty());
    }

    @Test
    void emptySourceDeletesEveryPreviouslyTrackedFile() {
        var previous = new FileTreeSnapshot(Map.of("a.jar", state(1, 2), "config.json", state(3, 4)));
        var current = FileTreeSnapshot.capture(directory.toString(), Set.of());

        assertEquals(Set.of("a.jar", "config.json"), current.getDeleted(previous));
        assertTrue(current.getAdded(previous).isEmpty());
        assertTrue(current.getModified(previous).isEmpty());
    }

    @Test
    void missingSnapshotIsEmptyButTruncatedPayloadFails() throws Exception {
        var file = directory.resolve("source.snapshot");
        assertTrue(FileTreeSnapshot.load(file.toFile()).paths().isEmpty());
        new FileTreeSnapshot(Map.of("a", state(1, 2))).save(file.toFile());
        var bytes = Files.readAllBytes(file);
        Files.write(file, java.util.Arrays.copyOf(bytes, bytes.length / 2));
        assertThrows(IllegalStateException.class, () -> FileTreeSnapshot.load(file.toFile()));
    }

    @Test
    void rejectsUnsupportedVersionAndMalformedState() throws Exception {
        var file = directory.resolve("source.snapshot");
        var root = new NBTTagCompound();
        root.setKey("mcu-file-tree-snapshot");
        root.setInteger("version", 2);
        root.setCompoundTag("files", new NBTTagCompound());
        NBT.writeZipped(root, Files.newOutputStream(file));
        var versionError = assertThrows(IllegalStateException.class, () -> FileTreeSnapshot.load(file.toFile()));
        assertEquals("Unsupported snapshot format version", versionError.getCause().getMessage());

        root.setInteger("version", 1);
        var states = new NBTTagCompound();
        var invalid = state(1, 2).toNBT();
        invalid.setByteArray("sha512", new byte[63]);
        states.setCompoundTag("a", invalid);
        root.setCompoundTag("files", states);
        NBT.writeZipped(root, Files.newOutputStream(file));
        var stateError = assertThrows(IllegalStateException.class, () -> FileTreeSnapshot.load(file.toFile()));
        assertInstanceOf(IllegalArgumentException.class, stateError.getCause());
    }

    @Test
    void failedEncodingPreservesPreviousSnapshot() {
        var file = directory.resolve("source.snapshot").toFile();
        new FileTreeSnapshot(Map.of("valid", state(1, 2))).save(file);
        var invalid = new FileTreeSnapshot(Map.of("invalid", new FileState(1, 2, "00")));
        assertThrows(IllegalArgumentException.class, () -> invalid.save(file));
        assertEquals(Set.of("valid"), FileTreeSnapshot.load(file).paths());
    }
}
