package me.gb2022.mcupdater.protocol;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;

/** Shared HMAC-SHA-512 challenge-response primitives for the MCU CDN handshake. */
public final class CDNAuthentication {
    public static final int NONCE_LENGTH = 32;
    public static final int PROOF_LENGTH = 64;
    private static final byte[] DOMAIN = "MCUpdater CDN nonce authentication v1\0".getBytes(StandardCharsets.UTF_8);

    private CDNAuthentication() {
    }

    public static byte[] proof(String serverId, String token, byte[] nonce) {
        if (serverId == null || serverId.isBlank() || serverId.length() > 128
                || token == null || token.isBlank() || token.length() > 512
                || nonce == null || nonce.length != NONCE_LENGTH) {
            throw new IllegalArgumentException("Invalid CDN challenge response input");
        }
        try {
            var mac = Mac.getInstance("HmacSHA512");
            mac.init(new SecretKeySpec(token.getBytes(StandardCharsets.UTF_8), "HmacSHA512"));
            mac.update(DOMAIN);
            mac.update(serverId.getBytes(StandardCharsets.UTF_8));
            return mac.doFinal(nonce);
        } catch (GeneralSecurityException error) {
            throw new IllegalStateException("HMAC-SHA-512 is unavailable", error);
        }
    }

    public static boolean verify(String serverId, String token, byte[] nonce, byte[] proof) {
        if (proof == null || proof.length != PROOF_LENGTH) {
            return false;
        }
        try {
            return MessageDigest.isEqual(proof(serverId, token, nonce), proof);
        } catch (IllegalArgumentException invalid) {
            return false;
        }
    }
}
