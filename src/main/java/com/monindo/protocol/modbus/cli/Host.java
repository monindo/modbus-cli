package com.monindo.protocol.modbus.cli;

import com.monindo.protocol.modbus.cli.config.Target;
import com.monindo.protocol.modbus.cli.safety.Confirmer;
import com.monindo.protocol.modbus.serial.SerialChannel;
import com.monindo.protocol.modbus.serial.jserialcomm.JSerialCommChannel;
import java.io.InputStream;
import java.nio.file.Path;
import java.time.Clock;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;

/**
 * What the CLI takes from the computer it runs on: the environment variables, the home directory, the operating
 * system, the terminal that confirms a change, the network and the clock. {@link #system()} is the real computer;
 * tests give their own. Immutable.
 */
public final class Host {

    private final Map<String, String> env;
    private final Path home;
    private final String os;
    private final Confirmer confirmer;
    private final Function<Target.Serial, SerialChannel> serialPorts;
    private final Clock clock;
    private final boolean shutdownHooks;
    private final Path directory;
    private final InputStream stdin;
    private final Shutdown shutdown;
    private final Optional<String> requester;
    private final boolean agentGate;

    /** Where the CLI registers what to do when the process stops on SIGINT or SIGTERM. */
    @FunctionalInterface
    public interface Shutdown {

        /**
         * Registers an action.
         *
         * @param name the name of the thread that runs it
         * @param action the action; it must return soon
         * @return the registration, to remove when the command ends normally
         */
        Runnable register(String name, Runnable action);
    }

    private Host(Map<String, String> env, Path home, String os, Confirmer confirmer, Function<Target.Serial, SerialChannel> serialPorts, Clock clock,
            boolean shutdownHooks, Path directory, InputStream stdin, Shutdown shutdown, Optional<String> requester,
            boolean agentGate) {
        this.shutdown = shutdown;
        this.requester = Objects.requireNonNull(requester, "requester");
        this.agentGate = agentGate;
        this.directory = Objects.requireNonNull(directory, "directory");
        this.stdin = Objects.requireNonNull(stdin, "stdin");
        this.env = Map.copyOf(env);
        this.home = Objects.requireNonNull(home, "home");
        this.os = Objects.requireNonNull(os, "os");
        this.confirmer = Objects.requireNonNull(confirmer, "confirmer");
        this.serialPorts = Objects.requireNonNull(serialPorts, "serialPorts");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.shutdownHooks = shutdownHooks;
    }

    /** The computer the process runs on: its environment, its terminal, its serial ports and the system clock. */
    public static Host system() {
        return new Host(System.getenv(), Path.of(System.getProperty("user.home", ".")),
                System.getProperty("os.name", "unknown"), Confirmer.terminal(), port -> JSerialCommChannel.of(port.port(), port.halfDuplex()), Clock.systemUTC(),
                true, Path.of("").toAbsolutePath(), System.in, Host::runtimeHook, Optional.empty(), false);
    }

    /**
     * A host for tests: no shutdown hook is registered.
     *
     * @param env the environment variables
     * @param home the home directory
     * @param os the name of the operating system, as {@code os.name} gives it
     * @param confirmer the answers to the confirmation questions
     * @param serialPorts opens a serial port
     * @param clock the clock of the audit trail and the cache
     * @return the host
     */
    public static Host of(Map<String, String> env, Path home, String os, Confirmer confirmer, Function<Target.Serial, SerialChannel> serialPorts,
            Clock clock) {
        return new Host(env, home, os, confirmer, serialPorts, clock, false, Path.of("").toAbsolutePath(),
                InputStream.nullInputStream(), (name, action) -> () -> { }, Optional.empty(), false);
    }

    /**
     * The same host, with another working directory.
     *
     * @param dir the working directory, absolute
     * @return the host
     */
    public Host inDirectory(Path dir) {
        return new Host(env, home, os, confirmer, serialPorts, clock, shutdownHooks, dir.toAbsolutePath(), stdin,
                shutdown, requester, agentGate);
    }

    /**
     * The same host, with another standard input.
     *
     * @param in the standard input
     * @return the host
     */
    public Host withStdin(InputStream in) {
        return new Host(env, home, os, confirmer, serialPorts, clock, shutdownHooks, directory, in, shutdown, requester, agentGate);
    }

    /**
     * The same host, with another place to register the stop actions. A test gives one to stop a command as Ctrl+C
     * does.
     *
     * @param registry where {@link #onShutdown} registers
     * @return the host
     */
    public Host withShutdown(Shutdown registry) {
        return new Host(env, home, os, confirmer, serialPorts, clock, shutdownHooks, directory, stdin,
                Objects.requireNonNull(registry, "registry"), requester, agentGate);
    }

    /**
     * The same computer without a terminal: no question is asked, and standard input is empty. The tool calls of
     * {@code mcp} run with it, because standard input carries the messages of the agent.
     *
     * @return the host
     */
    public Host withoutTerminal() {
        return new Host(env, home, os, question -> Optional.empty(), serialPorts, clock, shutdownHooks, directory,
                InputStream.nullInputStream(), shutdown, requester, agentGate);
    }

    /**
     * The same host, for the requests of an agent: the gate of the agents applies to each change (the
     * {@code mcp.writable} list of the site profile), the audit trail names the agent, and the confirmation comes
     * from the given confirmer, never from a terminal.
     *
     * @param via the name of the requester in the audit trail, such as {@code mcp}
     * @param confirmer the answers to the confirmation questions
     * @return the host
     */
    public Host forAgent(String via, Confirmer confirmer) {
        return new Host(env, home, os, Objects.requireNonNull(confirmer, "confirmer"), serialPorts, clock, shutdownHooks,
                directory, stdin, shutdown, Optional.of(via), true);
    }

    /**
     * The same host, for the requests of a person through another program of the CLI, such as the web explorer: the
     * audit trail names it, and the confirmation comes from the given confirmer, never from a terminal. The gate of
     * the agents does not apply.
     *
     * @param via the name of the requester in the audit trail, such as {@code ui}
     * @param confirmer the answers to the confirmation questions
     * @return the host
     */
    public Host forRequester(String via, Confirmer confirmer) {
        return new Host(env, home, os, Objects.requireNonNull(confirmer, "confirmer"), serialPorts, clock, shutdownHooks,
                directory, stdin, shutdown, Optional.of(via), false);
    }

    /** The agent that sends the requests of this host, such as {@code mcp}, or empty for a person. */
    public Optional<String> agent() {
        return agentGate ? requester : Optional.empty();
    }

    /** The program that sends the requests of this host, such as {@code mcp} or {@code ui}, or empty for the CLI. */
    public Optional<String> requester() {
        return requester;
    }

    /** The standard input of the process; an empty stream for a test host unless {@link #withStdin} gave one. */
    public InputStream stdin() {
        return stdin;
    }

    /** The working directory of the process, absolute. */
    public Path directory() {
        return directory;
    }

    /** The value of an environment variable, when it is set and not empty. */
    public Optional<String> env(String name) {
        String v = env.get(name);
        return v == null || v.isEmpty() ? Optional.empty() : Optional.of(v);
    }

    /** Every environment variable. */
    public Map<String, String> environment() {
        return env;
    }

    /** The home directory of the user. */
    public Path home() {
        return home;
    }

    /** Whether the operating system is macOS. */
    public boolean macOs() {
        return os.toLowerCase(Locale.ROOT).startsWith("mac");
    }

    /** Whether the operating system is Windows. */
    public boolean windows() {
        return os.toLowerCase(Locale.ROOT).startsWith("windows");
    }

    /** Asks a person to confirm a change. */
    public Confirmer confirmer() {
        return confirmer;
    }

    /** A new channel of a serial port; the client or the server opens it. */
    public SerialChannel serialChannel(Target.Serial port) {
        return serialPorts.apply(port);
    }

    /** The clock. */
    public Clock clock() {
        return clock;
    }

    /**
     * Runs an action when the process stops on SIGINT or SIGTERM. The real computer registers a shutdown hook; a test
     * host registers nothing unless {@link #withShutdown} gave a registry.
     *
     * @param name the name of the thread
     * @param action what to do: close the client, flush the audit trail
     * @return the registration, to remove when the command ends normally
     */
    public Runnable onShutdown(String name, Runnable action) {
        return shutdown.register(name, action);
    }

    /**
     * Runs an action at each SIGHUP. Only the real computer registers it, and only where the system has SIGHUP.
     *
     * @param action the action; it must return soon
     * @return whether the handler is installed
     */
    public boolean onHangUp(Runnable action) {
        return shutdownHooks && HangUp.handle(action);
    }

    private static Runnable runtimeHook(String name, Runnable action) {
        Thread hook = new Thread(action, name);
        Runtime.getRuntime().addShutdownHook(hook);
        return () -> {
            try {
                Runtime.getRuntime().removeShutdownHook(hook);
            } catch (IllegalStateException e) {
                // The process is stopping: the hook runs.
            }
        };
    }
}
