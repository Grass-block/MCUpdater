package me.gb2022.mcupdater.server;

import me.gb2022.mcupdater.ProductInfo;
import me.gb2022.mcupdater.server.version.VersionInfo;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.time.Instant;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

public final class DefaultConsoleController {
    private static final Logger LOGGER = LogManager.getLogger("Console");
    private static final Map<String, String> COMMANDS = new LinkedHashMap<>();

    static {
        COMMANDS.put("help", "help [command] - Show all commands or help for one command.");
        COMMANDS.put("credits", "credits - Show project authors and acknowledgements.");
        COMMANDS.put("sources", "sources - List configured sources/channels and their paths.");
        COMMANDS.put("versions", "versions <source> - List versions in chronological order.");
        COMMANDS.put("version", "version <source> <version> - Show a version's timestamp and change counts.");
        COMMANDS.put("changelog", "changelog <source> <version> - Show the version's update log.");
        COMMANDS.put("build", "build <source> <version> - Build a new version from the source's current files.");
        COMMANDS.put("cdn-upload", "cdn-upload - Request resource synchronization for all configured storage appenders.");
    }

    private final MCUpdaterServer server;
    private Thread inputThread;

    public DefaultConsoleController(MCUpdaterServer server) {
        this.server = server;
    }

    public synchronized void init() {
        if (this.inputThread != null) {
            return;
        }
        LOGGER.info("Console ready. Type 'help' for available commands.");
        this.inputThread = Thread.ofPlatform().daemon(true).name("mcu-console").unstarted(this::readInput);
        this.inputThread.start();
    }

    private void readInput() {
        // System.in belongs to the process; do not close it when the console reaches EOF.
        var reader = new BufferedReader(new InputStreamReader(System.in));
        try {
            while (!Thread.currentThread().isInterrupted()) {
                System.out.print(">> ");
                System.out.flush();
                var line = reader.readLine();
                if (line == null) {
                    return;
                }
                if (line.isBlank()) {
                    continue;
                }
                var input = line.strip().split("\\s+");
                handleCommand(input[0], Arrays.copyOfRange(input, 1, input.length));
            }
        } catch (IOException e) {
            LOGGER.error("Failed to read console input; console stopped.", e);
        }
    }

    public void handleCommand(String command, String[] arguments) {
        if (command == null || command.isBlank()) {
            return;
        }
        var name = command.strip().toLowerCase(Locale.ROOT);
        if (!COMMANDS.containsKey(name)) {
            LOGGER.warn("Unknown command '{}'. Type 'help' for available commands.", command);
            return;
        }
        if (arguments == null) {
            arguments = new String[0];
        }
        for (var argument : arguments) {
            if (argument == null || argument.isBlank()) {
                LOGGER.warn("Arguments must not be blank. Usage: {}", COMMANDS.get(name));
                return;
            }
        }

        try {
            switch (name) {
                case "help" -> help(arguments);
                case "credits" -> {
                    requireArguments(name, arguments, 0);
                    ProductInfo.credits().lines().forEach(LOGGER::info);
                }
                case "sources" -> {
                    requireArguments(name, arguments, 0);
                    sources();
                }
                case "versions" -> {
                    requireArguments(name, arguments, 1);
                    versions(arguments[0]);
                }
                case "version", "changelog" -> {
                    requireArguments(name, arguments, 2);
                    var version = findVersion(arguments[0], arguments[1]);
                    if (name.equals("version")) {
                        describe(version);
                    } else {
                        LOGGER.info("Changelog for {} / {}:\n{}", arguments[0], arguments[1],
                                this.server.versionManager().getVersionLog(arguments[0], arguments[1]));
                    }
                }
                case "build" -> {
                    requireArguments(name, arguments, 2);
                    build(arguments[0], arguments[1]);
                }
                case "cdn-upload" -> {
                    requireArguments(name, arguments, 0);
                    syncStorage();
                }
                default -> throw new IllegalStateException("Unhandled command: " + name);
            }
        } catch (IllegalArgumentException e) {
            LOGGER.warn(e.getMessage());
        } catch (Exception e) {
            LOGGER.error("Command '{}' failed.", name, e);
        }
    }

    private void help(String[] arguments) {
        if (arguments.length > 1) {
            throw new IllegalArgumentException("Usage: " + COMMANDS.get("help"));
        }
        if (arguments.length == 0) {
            LOGGER.info(" ================ Available commands ================ ");
            LOGGER.info("  [Note that source IDs and version IDs are case-sensitive]");
            COMMANDS.values().forEach((s)-> LOGGER.info(" - {}", s));
            LOGGER.info(" ==================================================== ");

            return;
        }
        var usage = COMMANDS.get(arguments[0].toLowerCase(Locale.ROOT));
        if (usage == null) {
            throw new IllegalArgumentException("Unknown command '" + arguments[0] + "'. Type 'help' for available commands.");
        }
        LOGGER.info(usage);
    }

    private static void requireArguments(String command, String[] arguments, int count) {
        if (arguments.length != count) {
            throw new IllegalArgumentException("Usage: " + COMMANDS.get(command));
        }
    }

    private void requireSource(String id) {
        if (!this.server.versionManager().getSources().containsKey(id)) {
            throw new IllegalArgumentException("Unknown source '" + id + "'. Type 'sources' to list configured sources.");
        }
    }

    private void sources() {
        var sources = this.server.versionManager().getSources();
        if (sources.isEmpty()) {
            LOGGER.info("No sources configured.");
            return;
        }
        sources.keySet().stream().sorted().forEach(id -> {
            var source = sources.get(id);
            LOGGER.info("{} - path: {}, required: {}", id, source.getPath(), source.meta().isEnforced());
        });
    }

    private void versions(String source) {
        requireSource(source);
        var versions = this.server.versionManager().getVersionsByChannel(source);
        if (versions.isEmpty()) {
            LOGGER.info("No versions found for '{}'.", source);
            return;
        }
        versions.values().stream()
                .sorted(Comparator.comparingLong(VersionInfo::getTimestamp).thenComparing(VersionInfo::getVersion))
                .forEach(this::describe);
    }

    private VersionInfo findVersion(String source, String id) {
        requireSource(source);
        var version = this.server.versionManager().getVersionsByChannel(source).get(id);
        if (version == null) {
            throw new IllegalArgumentException("Unknown version '" + id + "' for source '" + source + "'.");
        }
        return version;
    }

    private void describe(VersionInfo version) {
        LOGGER.info("{} / {} - time: {} ({}), updates: {}, deletes: {}, extracts: {}, assets: {}{}",
                version.getChannel(), version.getVersion(), Instant.ofEpochMilli(version.getTimestamp()),
                version.getTimestamp(), version.getUpdate().size(), version.getDelete().size(),
                version.getExtract().size(), version.getAssets().size(),
                version.getVersion().equals("__install") ? " [generated install snapshot]" : "");
    }

    private void build(String source, String id) {
        requireSource(source);
        // Version IDs become filenames on disk; reserve internal IDs and reject path/filename characters.
        if (id.startsWith("__") || id.equalsIgnoreCase("[initial]") || id.equals("..")
                || id.endsWith(".") || id.endsWith(" ")
                || id.toUpperCase(Locale.ROOT).matches("(?:CON|PRN|AUX|NUL|COM[1-9]|LPT[1-9])(?:\\..*)?")
                || id.chars().anyMatch(c -> c < 32 || "\\/:*?\"<>|".indexOf(c) >= 0)) {
            throw new IllegalArgumentException("Invalid or reserved version ID '" + id + "'. Use a valid filename without path separators.");
        }
        if (this.server.versionManager()
                       .getVersionsByChannel(source)
                       .keySet()
                       .stream()
                       .anyMatch(id::equalsIgnoreCase)) {
            throw new IllegalArgumentException("Version '" + id + "' already exists for source '" + source + "'. Choose a new version ID.");
        }
        LOGGER.info("Building version '{}' for source '{}'...", id, source);
        var version = this.server.versionManager().buildVersion(source, id);
        if (version == null) {
            LOGGER.error("Version build failed for source '{}'.", source);
            return;
        }
        describe(version);
    }

    private void syncStorage() {
        var appenders = this.server.versionManager().getStorageAppenderPipeline().list();
        if (appenders.isEmpty()) {
            LOGGER.info("No storage appenders configured.");
            return;
        }
        for (var appender : appenders) {
            try {
                appender.sync(this.server.storage());
                LOGGER.info("Synchronization requested for '{}'; check its upload logs for progress.", appender.getClass()
                                                                                                               .getSimpleName());
            } catch (Exception e) {
                LOGGER.error("Failed to request synchronization for '{}'.", appender.getClass().getSimpleName(), e);
            }
        }
    }
}
