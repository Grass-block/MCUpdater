package me.gb2022.mcupdater.protocol;

import io.netty.buffer.ByteBuf;
import me.gb2022.simpnet.packet.DeserializedConstructor;
import me.gb2022.simpnet.packet.Packet;
import me.gb2022.simpnet.util.BufferUtil;

public final class P30_CDNAuthenticate implements Packet {
    private final String serverId;

    public P30_CDNAuthenticate(String serverId) {
        if (serverId == null || serverId.isBlank() || serverId.length() > 128) {
            throw new IllegalArgumentException("Invalid CDN server ID");
        }
        this.serverId = serverId;
    }

    @DeserializedConstructor
    public P30_CDNAuthenticate(ByteBuf buffer) {
        this(BufferUtil.readString(buffer));
        requireEnd(buffer);
    }

    @Override public void write(ByteBuf buffer) {
        BufferUtil.writeString(buffer, serverId);
    }

    public String serverId() { return serverId; }

    private static void requireEnd(ByteBuf buffer) {
        if (buffer.isReadable()) throw new IllegalArgumentException("Unexpected CDN authentication payload");
    }
}
