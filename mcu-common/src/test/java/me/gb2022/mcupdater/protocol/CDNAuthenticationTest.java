package me.gb2022.mcupdater.protocol;

import io.netty.buffer.Unpooled;
import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;

class CDNAuthenticationTest {
    @Test
    void nonceProofIsBoundToServerAndFreshChallenge() {
        byte[] nonce = new byte[CDNAuthentication.NONCE_LENGTH];
        Arrays.fill(nonce, (byte) 7);
        var proof = CDNAuthentication.proof("main-server", "a-long-random-token", nonce);

        assertEquals(CDNAuthentication.PROOF_LENGTH, proof.length);
        assertTrue(CDNAuthentication.verify("main-server", "a-long-random-token", nonce, proof));
        assertFalse(CDNAuthentication.verify("other-server", "a-long-random-token", nonce, proof));
        assertFalse(CDNAuthentication.verify("main-server", "wrong-token", nonce, proof));
        nonce[0]++;
        assertFalse(CDNAuthentication.verify("main-server", "a-long-random-token", nonce, proof));
        assertFalse(CDNAuthentication.verify("main-server", "a-long-random-token", nonce, new byte[1]));
    }

    @Test
    void packetRegistryRoundTripsNonceExchangeWithoutSendingToken() {
        byte[] nonce = new byte[CDNAuthentication.NONCE_LENGTH];
        Arrays.fill(nonce, (byte) 3);
        var challenge = roundTrip(P3A_CDNAuthenticationChallenge.class,
                new P3A_CDNAuthenticationChallenge(nonce));
        assertArrayEquals(nonce, challenge.nonce());

        var proof = CDNAuthentication.proof("main-server", "secret-token", nonce);
        assertArrayEquals(proof, roundTrip(P3B_CDNAuthenticationProof.class,
                new P3B_CDNAuthenticationProof(proof)).proof());

        var hello = roundTrip(P30_CDNAuthenticate.class, new P30_CDNAuthenticate("main-server"));
        assertEquals("main-server", hello.serverId());
    }

    @Test
    void challengeAndProofRejectWrongWireLengths() {
        assertThrows(IllegalArgumentException.class, () -> new P3A_CDNAuthenticationChallenge(new byte[31]));
        assertThrows(IllegalArgumentException.class, () -> new P3B_CDNAuthenticationProof(new byte[63]));
        assertThrows(IllegalArgumentException.class, () -> new P30_CDNAuthenticate(" "));
    }

    @SuppressWarnings("unchecked")
    private static <T> T roundTrip(Class<T> type, T packet) {
        var buffer = Unpooled.buffer();
        try {
            MCUProtocol.REGISTRY.encode((me.gb2022.simpnet.packet.Packet) packet, buffer);
            var decoded = MCUProtocol.REGISTRY.decode(buffer);
            assertEquals(type, decoded.getClass());
            assertFalse(buffer.isReadable());
            return (T) decoded;
        } finally {
            buffer.release();
        }
    }
}
