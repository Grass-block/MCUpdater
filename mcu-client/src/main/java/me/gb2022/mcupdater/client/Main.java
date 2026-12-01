package me.gb2022.mcupdater.client;

import me.gb2022.mcupdater.client.ui.ClientUI;
import me.gb2022.mcupdater.client.ui.DesktopClientUI;
import me.gb2022.mcupdater.client.ui.desktop.NotificationService;
import me.gb2022.mcupdater.client.util.ApplicationEntry;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.atcgroup.mcupdater.util.FilePaths;

import java.io.File;
import java.lang.instrument.Instrumentation;
import java.lang.reflect.InvocationTargetException;

public interface Main {
    Logger LOGGER = LogManager.getLogger("MCU/Main");

    @ApplicationEntry
    static void premain(String agentArgs, Instrumentation inst) {
        boot();
    }

    @ApplicationEntry
    static void main(String[] args) {
        boot();
    }

    static ClientUI ui(Class<? extends ClientUI> type) {
        try {
            type.getDeclaredMethod("preload").invoke(null);

            return type.getDeclaredConstructor().newInstance();
        } catch (IllegalAccessException | InvocationTargetException | NoSuchMethodException |
                 InstantiationException e) {
            throw new RuntimeException(e);
        }
    }

    static void boot() {
        var ui = ui(DesktopClientUI.class);

        var file = new File(FilePaths.updater() + "/mcu-client.properties");
        NotificationService.getInstance().init();

        if (!file.exists() || file.length() == 0) {
            LOGGER.error("config file does not exist.");
        }

        var client = new MCUpdaterClient(ui);
        client.start();
    }
}
