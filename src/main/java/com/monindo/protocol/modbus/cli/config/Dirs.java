package com.monindo.protocol.modbus.cli.config;

import com.monindo.protocol.modbus.cli.Host;
import java.nio.file.Path;
import java.util.Optional;

/**
 * The directories of the CLI: configuration (site profiles), state (audit trail) and cache. XDG directories on Linux,
 * {@code ~/Library} on macOS, {@code %APPDATA%} and {@code %LOCALAPPDATA%} on Windows. {@code MODBUS_CONFIG_DIR} and
 * {@code MODBUS_STATE_DIR} override them; the cache is then {@code $MODBUS_STATE_DIR/cache}.
 *
 * @param config the configuration directory
 * @param state the state directory
 * @param cache the cache directory
 */
public record Dirs(Path config, Path state, Path cache) {

    /** The environment variable that overrides the configuration directory. */
    public static final String CONFIG_ENV = "MODBUS_CONFIG_DIR";
    /** The environment variable that overrides the state directory and the cache. */
    public static final String STATE_ENV = "MODBUS_STATE_DIR";

    /**
     * The directories on a host.
     *
     * @param host the host: its environment, home directory and operating system
     * @return the directories; nothing is created
     */
    public static Dirs of(Host host) {
        Path home = host.home();
        Path config;
        Path state;
        Path cache;
        if (host.windows()) {
            Path roaming = absolute(host.env("APPDATA")).orElse(home.resolve("AppData").resolve("Roaming"));
            Path local = absolute(host.env("LOCALAPPDATA")).orElse(home.resolve("AppData").resolve("Local"));
            config = roaming.resolve("modbus");
            state = local.resolve("modbus").resolve("state");
            cache = local.resolve("modbus").resolve("cache");
        } else if (host.macOs()) {
            config = home.resolve("Library").resolve("Application Support").resolve("modbus");
            state = config.resolve("state");
            cache = home.resolve("Library").resolve("Caches").resolve("modbus");
        } else {
            config = absolute(host.env("XDG_CONFIG_HOME")).orElse(home.resolve(".config")).resolve("modbus");
            state = absolute(host.env("XDG_STATE_HOME")).orElse(home.resolve(".local").resolve("state"))
                    .resolve("modbus");
            cache = absolute(host.env("XDG_CACHE_HOME")).orElse(home.resolve(".cache")).resolve("modbus");
        }
        Optional<Path> configOverride = host.env(CONFIG_ENV).map(Path::of);
        Optional<Path> stateOverride = host.env(STATE_ENV).map(Path::of);
        return new Dirs(configOverride.orElse(config), stateOverride.orElse(state),
                stateOverride.map(p -> p.resolve("cache")).orElse(cache));
    }

    /** The directory of the site profiles. */
    public Path sites() {
        return config.resolve("sites");
    }

    /** An XDG base directory: used only when it is an absolute path, as the XDG specification asks. */
    private static Optional<Path> absolute(Optional<String> value) {
        return value.map(Path::of).filter(Path::isAbsolute);
    }
}
