package me.gb2022.mcupdater.server.diff;

import com.google.gson.JsonObject;
import me.gb2022.commons.nbt.NBTTagCompound;

import java.io.File;
import java.io.FileInputStream;
import java.nio.ByteBuffer;
import java.security.MessageDigest;
import java.util.HexFormat;

public final class FileState {
    private final long lastModified;
    private final long size;
    private final String sha512;

    public FileState(long lastModified, long size, String sha512) {
        this.lastModified = lastModified;
        this.size = size;
        this.sha512 = sha512;
    }

    public static FileState capture(File file) {
        return new FileState(file.lastModified(), file.length(), calculateSHA512(file));
    }

    public static FileState fromJson(JsonObject object) {
        var lm = object.get("last_modified").getAsLong();
        var size = object.get("size").getAsLong();
        var sha512 = object.get("sha512").getAsString();
        return new FileState(lm, size, sha512);
    }

    public static FileState fromNBT(NBTTagCompound tag) {
        var size = tag.getLong("size");
        var hash = tag.getByteArray("sha512");
        if (size < 0 || hash.length != 64) {
            throw new IllegalArgumentException("Invalid file size or SHA-512 digest");
        }
        return new FileState(tag.getLong("last_modified"), size, HexFormat.of().formatHex(hash));
    }

    public NBTTagCompound toNBT() {
        var hash = HexFormat.of().parseHex(this.sha512);
        if (this.size < 0 || hash.length != 64) {
            throw new IllegalArgumentException("Invalid file size or SHA-512 digest");
        }
        var tag = new NBTTagCompound();
        tag.setLong("last_modified", this.lastModified);
        tag.setLong("size", this.size);
        tag.setByteArray("sha512", hash);
        return tag;
    }

    private static String calculateSHA512(File file) {
        try {
            var digest = MessageDigest.getInstance("SHA-512");
            try (var fis = new FileInputStream(file.getAbsolutePath()); var channel = fis.getChannel()) {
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

    public static boolean compare(FileState s1, FileState s2) {
        if (s1.lastModified != s2.lastModified) {
            return false;
        }
        if (s1.size != s2.size) {
            return false;
        }

        return s1.sha512.equals(s2.sha512);
    }

    public JsonObject toJson() {
        var json = new JsonObject();
        json.addProperty("last_modified", this.lastModified);
        json.addProperty("size", this.size);
        json.addProperty("sha512", this.sha512);

        return json;
    }
}
