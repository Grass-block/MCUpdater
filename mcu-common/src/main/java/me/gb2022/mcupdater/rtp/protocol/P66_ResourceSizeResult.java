package me.gb2022.mcupdater.rtp.protocol;

import io.netty.buffer.ByteBuf;
import me.gb2022.simpnet.packet.DeserializedConstructor;
import me.gb2022.simpnet.packet.Packet;

/** Result containing the combined size of available requested resources. */
public final class P66_ResourceSizeResult implements Packet {
    private final long totalSize;

    public P66_ResourceSizeResult(long totalSize) {
        if (totalSize < 0) throw new IllegalArgumentException("Negative resource size");
        this.totalSize = totalSize;
    }

    @DeserializedConstructor
    public P66_ResourceSizeResult(ByteBuf buffer) {
        this(buffer.readLong());
        RTPProtocol.requireEnd(buffer);
    }

    @Override public void write(ByteBuf buffer) { buffer.writeLong(this.totalSize); }
    public long getTotalSize() { return this.totalSize; }
}
