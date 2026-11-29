package me.gb2022.mcupdater.protocol;

import io.netty.buffer.ByteBuf;
import me.gb2022.simpnet.packet.DeserializedConstructor;
import me.gb2022.simpnet.packet.Packet;

/** Cumulative progress for objects missing from the CDN at the start of synchronization. */
public final class P33_CDNUploadProcessReport implements Packet {
    private final long receivedBytes;
    private final long totalBytes;
    private final int completedFiles;
    private final int totalFiles;
    private final boolean completed;

    public P33_CDNUploadProcessReport(long receivedBytes, long totalBytes, int completedFiles, int totalFiles, boolean completed) {
        if (receivedBytes < 0 || totalBytes < receivedBytes || completedFiles < 0 || totalFiles < completedFiles
                || (completed && (receivedBytes != totalBytes || completedFiles != totalFiles))) {
            throw new IllegalArgumentException("Invalid CDN upload progress");
        }
        this.receivedBytes = receivedBytes;
        this.totalBytes = totalBytes;
        this.completedFiles = completedFiles;
        this.totalFiles = totalFiles;
        this.completed = completed;
    }

    @DeserializedConstructor
    public P33_CDNUploadProcessReport(ByteBuf buffer) {
        this(buffer.readLong(), buffer.readLong(), buffer.readInt(), buffer.readInt(), buffer.readBoolean());
        if (buffer.isReadable()) throw new IllegalArgumentException("Unexpected progress payload");
    }

    @Override public void write(ByteBuf buffer) {
        buffer.writeLong(receivedBytes).writeLong(totalBytes).writeInt(completedFiles).writeInt(totalFiles).writeBoolean(completed);
    }

    public long receivedBytes() { return receivedBytes; }
    public long totalBytes() { return totalBytes; }
    public int completedFiles() { return completedFiles; }
    public int totalFiles() { return totalFiles; }
    public boolean completed() { return completed; }
}
