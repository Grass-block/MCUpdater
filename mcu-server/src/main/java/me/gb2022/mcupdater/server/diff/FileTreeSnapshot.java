package me.gb2022.mcupdater.server.diff;

import me.gb2022.commons.nbt.NBT;
import me.gb2022.commons.nbt.NBTTagCompound;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.*;

public final class FileTreeSnapshot {
    public static final Logger LOGGER = LogManager.getLogger("FileTreeSnapshot");
    private static final String ROOT_NAME = "mcu-file-tree-snapshot";
    private static final int FORMAT_VERSION = 1;

    private final Map<String, FileState> states;

    public FileTreeSnapshot(Map<String, FileState> states) {
        this.states = states;
    }

    public static FileTreeSnapshot load(File file) {
        if (!file.exists() || file.length() == 0) {
            return new FileTreeSnapshot(Collections.emptyMap());
        }

        try (var input = Files.newInputStream(file.toPath())) {
            var tag = NBT.readZipped(input);
            if (!(tag instanceof NBTTagCompound root) || !ROOT_NAME.equals(root.getKey())) {
                throw new IOException("Not a file tree snapshot");
            }
            if (root.getInteger("version") != FORMAT_VERSION) {
                throw new IOException("Unsupported snapshot format version");
            }
            if (!(root.getTag("files") instanceof NBTTagCompound files)) {
                throw new IOException("Missing snapshot file states");
            }
            var states = new HashMap<String, FileState>();
            for (var entry : files.getTagMap().entrySet()) {
                if (!(entry.getValue() instanceof NBTTagCompound state)) {
                    throw new IOException("Invalid file state: " + entry.getKey());
                }
                states.put(entry.getKey(), FileState.fromNBT(state));
            }
            return new FileTreeSnapshot(states);
        } catch (NoSuchFileException e) {
            return new FileTreeSnapshot(new HashMap<>());
        } catch (IOException | RuntimeException e) {
            throw new IllegalStateException("Failed to load file tree snapshot: " + file, e);
        }
    }

    /**
     * NBT v1: named root, integer version, and a compound of path -> file state.
     */
    public void save(File file) {
        var root = new NBTTagCompound();
        root.setKey(ROOT_NAME);
        root.setInteger("version", FORMAT_VERSION);
        var files = new NBTTagCompound();
        this.states.forEach((path, state) -> files.setCompoundTag(path, state.toNBT()));
        root.setCompoundTag("files", files);

        var target = file.toPath().toAbsolutePath();
        try {
            Files.createDirectories(target.getParent());
            var temporary = Files.createTempFile(target.getParent(), ".snapshot-", ".tmp");
            try {
                try (var output = Files.newOutputStream(temporary)) {
                    NBT.writeZipped(root, output);
                }
                try {
                    Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                } catch (AtomicMoveNotSupportedException e) {
                    Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING);
                }
            } finally {
                Files.deleteIfExists(temporary);
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to save file tree snapshot: " + file, e);
        }
    }

    public Set<String> getAdded(FileTreeSnapshot previous) {
        var result = new HashSet<>(this.paths());
        result.removeAll(previous.paths());
        return result;
    }

    public Set<String> getDeleted(FileTreeSnapshot previous) {
        var result = new HashSet<>(previous.paths());
        result.removeAll(this.paths());
        return result;
    }

    public Set<String> getModified(FileTreeSnapshot previous) {
        var intersection = new HashSet<>(previous.paths());
        intersection.retainAll(this.paths());
        intersection.removeIf(pth -> FileState.compare(this.states.get(pth), previous.states.get(pth)));

        return intersection;
    }

    public Set<String> paths() {
        return this.states.keySet();
    }

    public FileState getState(String path) {
        return this.states.get(path);
    }


    public static FileTreeSnapshot capture(String base, Set<String> paths) {
        var map = new HashMap<String, FileState>();

        for (var p : paths) {
            var file = new File(base, p);
            map.put(p, FileState.capture(file));
        }

        return new FileTreeSnapshot(map);
    }

    public static String calculateSHA512(File file) {
        try {
            var digest = MessageDigest.getInstance("SHA-512");
            try (var fis = new FileInputStream(file.getAbsolutePath()); FileChannel channel = fis.getChannel()) {
                var buffer = ByteBuffer.allocate(8192); // 8 KB buffer
                while (channel.read(buffer) != -1) {
                    buffer.flip();
                    digest.update(buffer);
                    buffer.clear();
                }
                return HexFormat.of().formatHex(digest.digest());
            }
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }
}
