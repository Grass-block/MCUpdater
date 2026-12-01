package me.gb2022.mcupdater.server;

import me.gb2022.commons.file.FilePath;
import me.gb2022.mcupdater.Main;
import me.gb2022.mcupdater.ResourceServer;
import me.gb2022.mcupdater.server.network.NetworkServer;
import me.gb2022.mcupdater.server.network.ServerNetworkMainHandler;
import me.gb2022.mcupdater.server.version.VersionManager;
import me.gb2022.mcupdater.storage.CASResourceStorage;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

public final class MCUpdaterServer {
    public static final Logger LOGGER = LogManager.getLogger("Server");

    private final NetworkServer networkServer = new NetworkServer();
    private final YamlConfiguration config = new YamlConfiguration();
    private final VersionManager versionManager = new VersionManager(this);
    private final DefaultConsoleController consoleHandler = new DefaultConsoleController(this);
    private final CASResourceStorage storage;
    private final ResourceServer resourceServer;

    public MCUpdaterServer() {
        this.storage = new CASResourceStorage(FilePath.RUNTIME.append("/resource"));
        this.resourceServer = new ResourceServer(this.storage);
    }

    public void start() {
        ServerRegistry.init();
        Main.loadConfig("server-config.yml", this.config);

        this.versionManager().init();
        this.consoleHandler.init();

        Thread.ofVirtual().name("mcu-nio-holder").start(() -> {
            try {
                var port = this.config().getInt("server-port");
                this.networkServer.run(port, i -> {
                    var config = config().getConfigurationSection("resource-server");
                    this.resourceServer.init(config, i);
                    i.handler(() -> new ServerNetworkMainHandler(this));
                });

                LOGGER.info("Network server started on port '{}'", port);
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
    }


    public CASResourceStorage storage() {
        return this.storage;
    }

    public ResourceServer resourceServer() {
        return this.resourceServer;
    }

    public VersionManager versionManager() {
        return this.versionManager;
    }

    public ConfigurationSection config() {
        return this.config.getConfigurationSection("config");
    }
}
