package me.gb2022.mcupdater.protocol;

import io.netty.buffer.ByteBuf;
import me.gb2022.simpnet.packet.DeserializedConstructor;
import me.gb2022.simpnet.packet.Packet;

import java.security.SecureRandom;

/** CDN -> source server: a fresh, fixed-size nonce for one authentication attempt. */
public final class P3A_CDNAuthenticationChallenge implements Packet {
    private static final SecureRandom RANDOM = new SecureRandom();
    private final byte[] nonce;

    public static P3A_CDNAuthenticationChallenge create() {
        var nonce = new byte[CDNAuthentication.NONCE_LENGTH];
        RANDOM.nextBytes(nonce);
        return new P3A_CDNAuthenticationChallenge(nonce);
    }

    public P3A_CDNAuthenticationChallenge(byte[] nonce) {
        if (nonce == null || nonce.length != CDNAuthentication.NONCE_LENGTH) {
            throw new IllegalArgumentException("CDN challenge nonce must contain 32 bytes");
        }
        this.nonce = nonce.clone();
    }

    @DeserializedConstructor
    public P3A_CDNAuthenticationChallenge(ByteBuf buffer) {
        if (buffer.readableBytes() != CDNAuthentication.NONCE_LENGTH) {
            throw new IllegalArgumentException("Invalid CDN challenge payload length");
        }
        this.nonce = new byte[CDNAuthentication.NONCE_LENGTH];
        buffer.readBytes(this.nonce);
    }

    @Override
    public void write(ByteBuf buffer) {
        buffer.writeBytes(this.nonce);
    }

    public byte[] nonce() {
        return this.nonce.clone();
    }
}
