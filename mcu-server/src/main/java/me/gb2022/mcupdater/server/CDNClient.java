package me.gb2022.mcupdater.server;

import io.netty.bootstrap.Bootstrap;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.nio.NioEventLoopGroup;
import io.netty.channel.socket.nio.NioSocketChannel;
import me.gb2022.commons.file.FilePath;
import me.gb2022.mcupdater.protocol.MCUProtocol;
import me.gb2022.mcupdater.protocol.P30_CDNAuthenticate;
import me.gb2022.mcupdater.protocol.P31_CDNAuthenticationResult;
import me.gb2022.mcupdater.protocol.P32_CASInventorySync;
import me.gb2022.mcupdater.protocol.P33_CDNUploadProcessReport;
import me.gb2022.mcupdater.protocol.CDNAuthentication;
import me.gb2022.mcupdater.protocol.P3A_CDNAuthenticationChallenge;
import me.gb2022.mcupdater.protocol.P3B_CDNAuthenticationProof;
import me.gb2022.mcupdater.rtp.RTPServer;
import me.gb2022.mcupdater.storage.CASResourceStorage;
import me.gb2022.simpnet.packet.Packet;
import me.gb2022.simpnet.packet.PacketInboundHandler;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.net.InetSocketAddress;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Outbound, reverse-RTP CAS publisher. Usage: CDNClient <cas-path> <serverId> <token> <host[:port]>.
 */
public interface CDNClient {
    Logger LOGGER = LogManager.getLogger("CDNClient");
    AtomicBoolean ASYNC_CLI_RUNNING = new AtomicBoolean(false);
    int DEFAULT_PORT = 9178;

    static void run(CASResourceStorage storage, InetSocketAddress address, String id, String token) throws Exception {
        // Snapshot filesystem metadata on the caller's application thread, never on a Netty EventLoop.
        var inventory = new P32_CASInventorySync(storage.listResources().stream()
                .map(meta -> new P32_CASInventorySync.ObjectInfo(meta.getSha1(), meta.getLength())).toList());
        var completion = new CompletableFuture<Void>();
        var eventLoop = new NioEventLoopGroup(1);
        var rtp = new RTPServer(storage);

        try {
            var b = new Bootstrap();
            b.group(eventLoop);
            b.channel(NioSocketChannel.class);
            b.handler(MCUProtocol.initializer()
                                 .config(i -> i.handler(() -> new AuthenticationHandler(id, token, inventory, rtp, completion))));

            MCUProtocol.clientOptions(b);
            var channel = b.connect(address).sync().channel();
            channel.closeFuture().sync();
            completion.get();
        } finally {
            rtp.close();
            try {
                rtp.termination().toCompletableFuture().get();
            } finally {
                eventLoop.shutdownGracefully(0, 5, java.util.concurrent.TimeUnit.SECONDS).syncUninterruptibly();
            }
        }
    }

    static Future<?> start(CASResourceStorage storage, InetSocketAddress address, String id, String token) {
        if (!ASYNC_CLI_RUNNING.compareAndSet(false, true)) {
            LOGGER.error("Only one cdn upload connection can run once.");
            return CompletableFuture.failedFuture(new IllegalStateException("CDN upload already running"));
        }
        var pool = Executors.newSingleThreadExecutor();
        try {
            var task = new java.util.concurrent.FutureTask<Void>(() -> {
                run(storage, address, id, token);
                return null;
            }) {
                @Override public void run() {
                    try {
                        super.run();
                    } finally {
                        ASYNC_CLI_RUNNING.set(false);
                    }
                }
            };
            pool.execute(task);
            return task;
        } catch (RuntimeException error) {
            ASYNC_CLI_RUNNING.set(false);
            throw error;
        } finally {
            pool.shutdown();
        }
    }

    static void main(String[] args) throws Exception {
        if (args.length != 4) {
            throw new IllegalArgumentException("Usage: CDNClient <cas-path> <serverId> <token> <host[:port]>");
        }
        var casPath = Path.of(args[0]).toAbsolutePath().normalize();
        var serverId = args[1];
        var token = args[2];
        var address = parseAddress(args[3]);
        try (var storage = new CASResourceStorage(new FilePath(casPath.toString()))) {
            run(storage, address, serverId, token);
        }
    }

    private static InetSocketAddress parseAddress(String host) {
        if (host.startsWith("[")) {
            int end = host.indexOf(']');
            if (end < 0) {
                throw new IllegalArgumentException("Invalid IPv6 host");
            }
            int port = host.length() == end + 1 ? DEFAULT_PORT : Integer.parseInt(host.substring(end + 2));
            return new InetSocketAddress(host.substring(1, end), port);
        }
        int colon = host.lastIndexOf(':');
        if (colon > 0 && host.indexOf(':') == colon) {
            return new InetSocketAddress(host.substring(0, colon), Integer.parseInt(host.substring(colon + 1)));
        }
        return new InetSocketAddress(host, DEFAULT_PORT);
    }

    final class AuthenticationHandler extends PacketInboundHandler {
        private final String serverId;
        private final String token;
        private final P32_CASInventorySync inventory;
        private final RTPServer rtp;
        private final CompletableFuture<Void> completion;
        private boolean authenticated;
        private boolean proofSent;
        private java.util.concurrent.ScheduledFuture<?> authTimeout;

        private AuthenticationHandler(String serverId, String token, P32_CASInventorySync inventory, RTPServer rtp,
                                      CompletableFuture<Void> completion) {
            this.serverId = serverId;
            this.token = token;
            this.inventory = inventory;
            this.rtp = rtp;
            this.completion = completion;
        }

        @Override
        public void channelActive(ChannelHandlerContext ctx) {
            authTimeout = ctx.executor().schedule(() -> {
                completion.completeExceptionally(new java.util.concurrent.TimeoutException("CDN authentication timed out"));
                ctx.close();
            }, 30, java.util.concurrent.TimeUnit.SECONDS);
            ctx.writeAndFlush(new P30_CDNAuthenticate(serverId)).addListener(sent -> {
                if (!sent.isSuccess()) {
                    completion.completeExceptionally(sent.cause());
                    ctx.close();
                }
            });
            ctx.fireChannelActive();
        }

        @Override
        protected void channelRead0(ChannelHandlerContext ctx, Packet packet) {
            if (packet instanceof P3A_CDNAuthenticationChallenge challenge) {
                if (this.proofSent || this.authenticated) {
                    ctx.close();
                    return;
                }
                var proof = CDNAuthentication.proof(this.serverId, this.token, challenge.nonce());
                this.proofSent = true;
                ctx.writeAndFlush(new P3B_CDNAuthenticationProof(proof)).addListener(sent -> {
                    if (!sent.isSuccess()) {
                        completion.completeExceptionally(sent.cause());
                        ctx.close();
                    }
                });
            } else if (packet instanceof P31_CDNAuthenticationResult result) {
                if (authTimeout != null) authTimeout.cancel(false);
                if (!this.proofSent || this.authenticated || !result.accepted()) {
                    LOGGER.error("CDN authentication rejected: {}", result.message());
                    completion.completeExceptionally(new IllegalStateException("CDN authentication rejected: " + result.message()));
                    ctx.close();
                    return;
                }
                this.authenticated = true;
                LOGGER.info("CDN authentication accepted for {}", serverId);
                ctx.pipeline().addLast("reverse-rtp", rtp.masterHandler());
                ctx.writeAndFlush(inventory).addListener(sent -> {
                    if (!sent.isSuccess()) {
                        completion.completeExceptionally(sent.cause());
                        ctx.close();
                    }
                });
            } else if (packet instanceof P33_CDNUploadProcessReport report && this.authenticated) {
                LOGGER.info("CDN upload: {}/{} files, {}/{} bytes ({}%){}",
                        report.completedFiles(), report.totalFiles(), report.receivedBytes(), report.totalBytes(),
                        report.totalBytes() == 0 ? (report.completed() ? 100 : 0)
                                : Math.round(report.receivedBytes() * 100.0 / report.totalBytes()),
                        report.completed() ? " - completed" : "");
                if (report.completed()) completion.complete(null);
            } else if (this.authenticated) {
                ctx.fireChannelRead(packet);
            } else {
                ctx.close();
            }
        }

        @Override public void channelInactive(ChannelHandlerContext ctx) {
            if (authTimeout != null) authTimeout.cancel(false);
            completion.completeExceptionally(new java.io.IOException("CDN disconnected before upload completion"));
            ctx.fireChannelInactive();
        }

        @Override public void exceptionCaught(ChannelHandlerContext ctx, Throwable error) {
            completion.completeExceptionally(error);
            LOGGER.error("CDN upload failed", error);
            ctx.close();
        }
    }
}
