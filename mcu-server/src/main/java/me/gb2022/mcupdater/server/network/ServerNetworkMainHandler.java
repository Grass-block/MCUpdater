package me.gb2022.mcupdater.server.network;

import io.netty.channel.ChannelHandlerContext;
import me.gb2022.mcupdater.protocol.*;
import me.gb2022.mcupdater.server.MCUpdaterServer;
import me.gb2022.simpnet.packet.Packet;
import me.gb2022.simpnet.packet.PacketInboundHandler;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

public final class ServerNetworkMainHandler extends PacketInboundHandler {
    public static final Logger LOGGER = LogManager.getLogger("Network");

    private final MCUpdaterServer server;

    public ServerNetworkMainHandler(MCUpdaterServer server) {
        this.server = server;
    }


    @Override
    protected void channelRead0(ChannelHandlerContext ctx, Packet msg) {
        if (msg instanceof P01_ClientHandshake packet) {
            this.handleClientHandshake(ctx, packet);
            return;
        }
        if (msg instanceof P10_ChannelHeaderRequest) {
            this.handleChannelHeaderRequest(ctx);
            return;
        }
        if (msg instanceof P12_UpdateRequest packet) {
            this.handleUpdateRequest(ctx, packet);
        }

        ctx.fireChannelRead(msg);
    }

    private void handleClientHandshake(ChannelHandlerContext ctx, P01_ClientHandshake packet) {
        var config = this.server.config().getConfigurationSection("storage-appender.mcu-cdn");
        var order = this.server.config().getStringList("storage-appender.order");

        if (config == null || !order.contains("mcu-cdn")) {
            LOGGER.warn("No CDN config found, reply as NO_CDN.");
            ctx.writeAndFlush(P02_ServerHandshake.noCDN());
        } else {
            var host = config.getString("address");
            var port = config.getInt("port");
            ctx.writeAndFlush(P02_ServerHandshake.hasCDN(host, port));
        }

        LOGGER.info("New client: '{}' (remote:{}) connected.", packet.getClientId(), ctx.channel().remoteAddress());
    }

    private void handleChannelHeaderRequest(ChannelHandlerContext ctx) {
        var message = new P11_ChannelHeaders();

        for (var e : this.server.versionManager().getSources().entrySet()) {
            message.getChannels().put(e.getKey(), e.getValue().meta());
        }

        ctx.writeAndFlush(message);
    }

    private void handleUpdateRequest(ChannelHandlerContext ctx, P12_UpdateRequest packet) {
        var header = this.server.versionManager().compile(packet.getCurrentVersions());
        ctx.writeAndFlush(new P13_VersionHeaders(header));

        LOGGER.info("Client '{}' requested update of {} channels.", ctx.channel().remoteAddress(), header.getVersions()
                                                                                                         .size());
    }
}
