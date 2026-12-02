package me.gb2022.mcupdater.rtp;

import io.netty.bootstrap.Bootstrap;
import io.netty.bootstrap.ServerBootstrap;
import io.netty.channel.Channel;
import io.netty.channel.ChannelInitializer;
import io.netty.channel.nio.NioEventLoopGroup;
import io.netty.channel.socket.SocketChannel;
import io.netty.channel.socket.nio.NioServerSocketChannel;
import io.netty.channel.socket.nio.NioSocketChannel;
import me.gb2022.commons.file.FilePath;
import me.gb2022.mcupdater.protocol.MCUProtocol;
import me.gb2022.mcupdater.storage.CASResourceStorage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static me.gb2022.mcupdater.rtp.TransferTestSupport.*;
import static org.junit.jupiter.api.Assertions.*;

/** Uses the production listener topology: every new socket is a Master, without test-only Worker association. */
class RTPMasterConnectionTest {
    @TempDir
    Path directory;

    @Test
    void standaloneMasterTransfersInlineRangedEmptyAndConsecutiveBatches() throws Exception {
        transfer(false);
    }

    @Test
    void handlerAttachedToEstablishedMasterTransfersAndCanBeRemoved() throws Exception {
        transfer(true);
    }

    private void transfer(boolean attachLater) throws Exception {
        var boss = new NioEventLoopGroup(1);
        var workers = new NioEventLoopGroup(1);
        var sender = new NioEventLoopGroup(1);
        var connections = new AtomicInteger();
        var accepted = new CopyOnWriteArrayList<Channel>();
        var downloads = this.directory.resolve("downloads");
        byte[] small = {1, 2, 3};
        byte[] large = new byte[MTU * 8 + 17];
        new java.util.Random(42).nextBytes(large);
        byte[] empty = {};
        String missing = "f".repeat(40);
        Channel listener = null;
        Channel master = null;
        try (var storage = new CASResourceStorage(new FilePath(this.directory.resolve("cas").toString()));
             var server = new RTPServer(storage);
             var client = new RTPClient(new FilePath(downloads.toString()), true)) {
            for (var data : List.of(small, large, empty)) {
                var source = Files.write(this.directory.resolve(hash(data)), data);
                storage.registerResource(source.toFile());
            }
            try {
                listener = new ServerBootstrap().group(boss, workers).channel(NioServerSocketChannel.class)
                        .childHandler(new ChannelInitializer<SocketChannel>() {
                            @Override
                            protected void initChannel(SocketChannel socket) {
                                connections.incrementAndGet();
                                accepted.add(socket);
                                socket.pipeline().addLast(MCUProtocol.initializer().handler(server::masterHandler));
                            }
                        }).bind("127.0.0.1", 0).sync().channel();
                if (attachLater) {
                    master = new Bootstrap().group(sender).channel(NioSocketChannel.class)
                            .handler(MCUProtocol.initializer()).connect(listener.localAddress()).sync().channel();
                    var channel = master;
                    channel.eventLoop().submit(() -> channel.pipeline().addLast(client.masterHandler())).sync();
                    verifyTransfer(client, small, large, empty, missing, connections);
                    channel.eventLoop().submit(() -> channel.pipeline().remove(client.masterHandler())).sync();
                    assertNull(channel.pipeline().context(FileReceiver.class), "Removing RTP must remove its data handler");
                    assertTrue(channel.isActive());
                } else {
                    try (var ignored = RTPClient.runStandalone(client,
                            (java.net.InetSocketAddress) listener.localAddress())) {
                        verifyTransfer(client, small, large, empty, missing, connections);
                    }
                }
            } finally {
                client.close();
                if (master != null) master.close().syncUninterruptibly();
                accepted.forEach(Channel::close);
                if (listener != null) listener.close().syncUninterruptibly();
                server.close();
                await(client.termination());
                await(server.termination());
            }
        } finally {
            var a = sender.shutdownGracefully(0, 5, TimeUnit.SECONDS);
            var b = workers.shutdownGracefully(0, 5, TimeUnit.SECONDS);
            var c = boss.shutdownGracefully(0, 5, TimeUnit.SECONDS);
            a.syncUninterruptibly();
            b.syncUninterruptibly();
            c.syncUninterruptibly();
        }
    }

    private void verifyTransfer(RTPClient client, byte[] small, byte[] large, byte[] empty,
                                String missing, AtomicInteger connections) throws Exception {
        assertFalse(await(client.runInit()).supportsHTTP());
        assertEquals(small.length + large.length + empty.length,
                await(client.requestResourceSize(new String[]{hash(small), hash(large), hash(empty), missing})));
        var updates = new CopyOnWriteArrayList<TransferProgress>();
        var result = await(client.requestFiles(new String[]{hash(small), hash(large), hash(empty), missing}, updates::add));
        assertArrayEquals(small, Files.readAllBytes(result.files().get(hash(small))));
        assertArrayEquals(large, Files.readAllBytes(result.files().get(hash(large))));
        assertEquals(0, Files.size(result.files().get(hash(empty))));
        assertEquals(List.of(missing), result.missingIds());
        assertTrue(updates.get(updates.size() - 1).completed());
        assertEquals(small.length + large.length, updates.get(updates.size() - 1).receivedBytes());
        var second = await(client.requestFiles(new String[]{hash(small)}, ignored -> {}));
        assertArrayEquals(small, Files.readAllBytes(second.files().get(hash(small))));
        assertEquals(1, connections.get(), "Downloads must reuse the Master socket");
    }
}
