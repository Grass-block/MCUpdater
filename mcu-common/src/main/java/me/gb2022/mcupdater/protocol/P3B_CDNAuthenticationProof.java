package me.gb2022.mcupdater.protocol;

import io.netty.buffer.ByteBuf;
import me.gb2022.simpnet.packet.DeserializedConstructor;
import me.gb2022.simpnet.packet.Packet;

/** Source server -> CDN: HMAC-SHA-512 proof for the outstanding one-time challenge. */
public final class P3B_CDNAuthenticationProof implements Packet {
    private final byte[] proof;

    public P3B_CDNAuthenticationProof(byte[] proof) {
        if (proof == null || proof.length != CDNAuthentication.PROOF_LENGTH) {
            throw new IllegalArgumentException("CDN authentication proof must contain 64 bytes");
        }
        this.proof = proof.clone();
    }

    @DeserializedConstructor
    public P3B_CDNAuthenticationProof(ByteBuf buffer) {
        if (buffer.readableBytes() != CDNAuthentication.PROOF_LENGTH) {
            throw new IllegalArgumentException("Invalid CDN authentication proof length");
        }
        this.proof = new byte[CDNAuthentication.PROOF_LENGTH];
        buffer.readBytes(this.proof);
    }

    @Override
    public void write(ByteBuf buffer) {
        buffer.writeBytes(this.proof);
    }

    public byte[] proof() {
        return this.proof.clone();
    }
}
