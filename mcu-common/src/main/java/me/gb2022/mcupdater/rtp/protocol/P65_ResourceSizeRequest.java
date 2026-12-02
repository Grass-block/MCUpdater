package me.gb2022.mcupdater.rtp.protocol;

import io.netty.buffer.ByteBuf;
import me.gb2022.simpnet.packet.DeserializedConstructor;
import me.gb2022.simpnet.packet.Packet;
import me.gb2022.simpnet.util.BufferUtil;

import java.util.List;

/** Requests the combined size of a set of available resources. */
public final class P65_ResourceSizeRequest implements Packet {
    public static final int MAX_FILES = 32;
    private final List<String> resourceIds;

    public P65_ResourceSizeRequest(List<String> resourceIds) {
        if (resourceIds == null || resourceIds.size() > MAX_FILES || resourceIds.stream().distinct().count() != resourceIds.size()) {
            throw new IllegalArgumentException("Invalid resource size request");
        }
        resourceIds.forEach(RTPProtocol::validateSha1);
        this.resourceIds = List.copyOf(resourceIds);
    }

    @DeserializedConstructor
    public P65_ResourceSizeRequest(ByteBuf buffer) {
        int count = buffer.readInt();
        if (count < 0 || count > MAX_FILES) throw new IllegalArgumentException("Invalid resource count");
        var ids = new java.util.ArrayList<String>(count);
        for (int i = 0; i < count; i++) ids.add(BufferUtil.readString(buffer));
        if (ids.stream().distinct().count() != ids.size()) throw new IllegalArgumentException("Duplicate resource id");
        ids.forEach(RTPProtocol::validateSha1);
        this.resourceIds = List.copyOf(ids);
        RTPProtocol.requireEnd(buffer);
    }

    @Override public void write(ByteBuf buffer) {
        buffer.writeInt(this.resourceIds.size());
        this.resourceIds.forEach(id -> BufferUtil.writeString(buffer, id));
    }

    public List<String> getResourceIds() { return this.resourceIds; }
}
