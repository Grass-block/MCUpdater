package me.gb2022.mcupdater.cdn;

import io.netty.bootstrap.ServerBootstrap;
import io.netty.channel.Channel;
import io.netty.channel.ChannelInitializer;
import io.netty.channel.embedded.EmbeddedChannel;
import io.netty.channel.nio.NioEventLoopGroup;
import io.netty.channel.socket.SocketChannel;
import io.netty.channel.socket.nio.NioServerSocketChannel;
import me.gb2022.commons.file.FilePath;
import me.gb2022.mcupdater.protocol.CDNAuthentication;
import me.gb2022.mcupdater.protocol.MCUProtocol;
import me.gb2022.mcupdater.protocol.P30_CDNAuthenticate;
import me.gb2022.mcupdater.protocol.P31_CDNAuthenticationResult;
import me.gb2022.mcupdater.protocol.P3A_CDNAuthenticationChallenge;
import me.gb2022.mcupdater.protocol.P3B_CDNAuthenticationProof;
import me.gb2022.mcupdater.rtp.RTPServer;
import me.gb2022.mcupdater.storage.CASResourceStorage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.nio.file.Files;
import java.util.Map;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class CDNTransferHandlerTest {
    @TempDir
    Path directory;

    @Test
    void acceptsFreshProofAndRejectsReplayedProof() {
        var storage = new CASResourceStorage(new FilePath(this.directory.resolve("cas").toString()));
        var channel = new EmbeddedChannel(new CDNTransferHandler(Map.of("main", "high-entropy-token"), storage));
        try {
            channel.writeInbound(new P30_CDNAuthenticate("main"));
            var challenge = channel.readOutbound();
            assertInstanceOf(P3A_CDNAuthenticationChallenge.class, challenge);
            byte[] nonce = ((P3A_CDNAuthenticationChallenge) challenge).nonce();
            var proof = new P3B_CDNAuthenticationProof(
                    CDNAuthentication.proof("main", "high-entropy-token", nonce));

            channel.writeInbound(proof);
            var accepted = channel.<P31_CDNAuthenticationResult>readOutbound();
            assertTrue(accepted.accepted());

            channel.writeInbound(proof);
            assertFalse(channel.isActive(), "A consumed challenge cannot authenticate twice");
        } finally {
            channel.finishAndReleaseAll();
            storage.close();
        }
    }

    @Test
    void rejectsWrongProofWithoutEnablingInventorySync() {
        var storage = new CASResourceStorage(new FilePath(this.directory.resolve("cas").toString()));
        var channel = new EmbeddedChannel(new CDNTransferHandler(Map.of("main", "high-entropy-token"), storage));
        try {
            channel.writeInbound(new P30_CDNAuthenticate("main"));
            var challenge = (P3A_CDNAuthenticationChallenge) channel.readOutbound();
            var proof = new P3B_CDNAuthenticationProof(
                    CDNAuthentication.proof("main", "wrong-token", challenge.nonce()));

            channel.writeInbound(proof);
            var rejected = channel.<P31_CDNAuthenticationResult>readOutbound();
            assertFalse(rejected.accepted());
            assertFalse(channel.isActive());
        } finally {
            channel.finishAndReleaseAll();
            storage.close();
        }
    }

    @Test
    void reverseRtpSyncRepairsSameLengthCorruptionAndCompletesUpload() throws Exception {
        var boss = new NioEventLoopGroup(1);
        var workers = new NioEventLoopGroup(1);
        Channel listener = null;
        byte[] expected = new byte[96 * 1024];
        new java.util.Random(57).nextBytes(expected);
        var resourceId = java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-1").digest(expected));
        var sourceStorage = new CASResourceStorage(new FilePath(this.directory.resolve("source-cas").toString()));
        var targetStorage = new CASResourceStorage(new FilePath(this.directory.resolve("target-cas").toString()));
        var sourceFile = Files.write(this.directory.resolve("source-object"), expected);
        sourceStorage.registerResource(sourceFile.toFile());
        targetStorage.registerResource(sourceFile.toFile());
        var corrupted = targetStorage.getResource(resourceId).orElseThrow().toPath();
        byte[] invalid = expected.clone();
        invalid[invalid.length / 2] ^= 0x7f;
        Files.write(corrupted, invalid);
        var targetRtp = new RTPServer(targetStorage);
        try {
            var protocol = MCUProtocol.initializer().config(i -> {
                i.handler(() -> new CDNTransferHandler(Map.of("main", "high-entropy-token"), targetStorage));
                i.handler(targetRtp::masterHandler);
            });
            listener = new ServerBootstrap().group(boss, workers).channel(NioServerSocketChannel.class)
                    .childHandler(new ChannelInitializer<SocketChannel>() {
                        @Override protected void initChannel(SocketChannel socket) { socket.pipeline().addLast(protocol); }
                    }).bind("127.0.0.1", 0).sync().channel();

            var address = (java.net.InetSocketAddress) listener.localAddress();
            var upload = new FutureTask<Void>(() -> {
                me.gb2022.mcupdater.server.CDNClient.run(sourceStorage, address, "main", "high-entropy-token");
                return null;
            });
            var uploadThread = new Thread(upload, "cdn-upload-integration-test");
            uploadThread.start();
            upload.get(30, TimeUnit.SECONDS);

            assertArrayEquals(expected, Files.readAllBytes(corrupted), "same-length corrupt CAS object must be replaced");
            assertEquals(1, targetStorage.listResources().stream().filter(meta -> meta.getSha1().equals(resourceId)).count());
        } finally {
            if (listener != null) listener.close().syncUninterruptibly();
            targetRtp.close();
            targetRtp.termination().toCompletableFuture().get(10, TimeUnit.SECONDS);
            sourceStorage.close();
            targetStorage.close();
            boss.shutdownGracefully(0, 5, TimeUnit.SECONDS).syncUninterruptibly();
            workers.shutdownGracefully(0, 5, TimeUnit.SECONDS).syncUninterruptibly();
        }
    }
}
