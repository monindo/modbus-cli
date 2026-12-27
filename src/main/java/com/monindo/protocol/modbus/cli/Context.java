package com.monindo.protocol.modbus.cli;

import com.monindo.protocol.modbus.cli.output.OutputFormat;
import com.monindo.protocol.modbus.cli.output.Text;
import com.monindo.protocol.modbus.DiagnosticEvent;
import java.io.PrintWriter;
import java.io.Writer;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * What every command of one run shares: where the data and the diagnostics go, whether a person reads them, the
 * global options, the host and the session. Data goes to standard output, diagnostics to standard error. Not
 * thread-safe: one run, one thread, except {@link #println(String)} and {@link #note(String)}, which a stream such as
 * {@code watch} calls from the callback thread of the client; both are synchronized.
 */
public final class Context implements AutoCloseable {

    private final PrintWriter out;
    private final PrintWriter err;
    private final boolean terminal;
    private final RootCommand root;
    private final Host host;
    private Session session;

    /**
     * Makes the context of one run on the real computer.
     *
     * @param out where the data goes
     * @param err where the diagnostics go
     * @param terminal whether a person reads the output: the default output format follows it
     * @param root the root command, which holds the global options
     */
    public Context(Writer out, Writer err, boolean terminal, RootCommand root) {
        this(out, err, terminal, root, Host.system());
    }

    /**
     * Makes the context of one run.
     *
     * @param out where the data goes
     * @param err where the diagnostics go
     * @param terminal whether a person reads the output: the default output format follows it
     * @param root the root command, which holds the global options
     * @param host the computer: environment, terminal, network, clock
     */
    public Context(Writer out, Writer err, boolean terminal, RootCommand root, Host host) {
        this.out = new PrintWriter(Objects.requireNonNull(out, "out"), true);
        this.err = new PrintWriter(Objects.requireNonNull(err, "err"), true);
        this.terminal = terminal;
        this.root = Objects.requireNonNull(root, "root");
        this.host = Objects.requireNonNull(host, "host");
    }

    /** The writer of the data, for picocli. */
    PrintWriter outWriter() {
        return out;
    }

    /** The writer of the diagnostics, for picocli. */
    PrintWriter errWriter() {
        return err;
    }

    /** Writes data, as it is, and flushes it. */
    public synchronized void print(String text) {
        out.print(text);
        out.flush();
    }

    /** Writes one line of data. */
    public synchronized void println(String line) {
        out.println(line);
        out.flush();
    }

    /** Writes one line of diagnostics on standard error: an error or a refusal. {@code --quiet} keeps it. */
    public synchronized void diagnostic(String line) {
        err.println(line);
        err.flush();
    }

    /**
     * Writes a diagnostic event of the Modbus libraries: a {@code warning:} line for a problem, unless
     * {@code --quiet} is given, and a trace line with {@code --verbose} for a connection change. The detail can hold
     * text of the network: it is escaped. Give it to each client and server that a command builds, so that the
     * libraries do not write their default log.
     */
    public void libraryEvent(DiagnosticEvent e) {
        progress("event", Map.of("type", e.type().name(), "peer", Text.oneLine(e.peer()), "detail",
                Text.oneLine(e.detail())));
        String line = e.type() + " " + Text.oneLine(e.peer()) + ": " + Text.oneLine(e.detail());
        switch (e.type()) {
            case CONNECTED, DISCONNECTED, RECONNECTED, RETRY, TIMEOUT -> trace("event " + line);
            default -> note("warning: " + line);
        }
    }

    /** Writes a note or a warning on standard error, unless {@code --quiet} is given. */
    public synchronized void note(String line) {
        if (!root.quiet()) {
            err.println(line);
            err.flush();
        }
    }

    /**
     * Tells how far the command is, for a page that shows it. On the command line it does nothing. Safe from any
     * thread.
     *
     * @param kind what the values are about, such as {@code scan}
     * @param values the values, for the JSON writer of the CLI
     */
    public void progress(String kind, Map<String, Object> values) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("kind", kind);
        m.putAll(values);
        host.progress(m);
    }

    /** Writes a request and its time on standard error, with {@code --verbose}. */
    public synchronized void trace(String line) {
        if (root.verbose()) {
            err.println("> " + line);
            err.flush();
        }
    }

    /** Whether a person reads the output. */
    public boolean terminal() {
        return terminal;
    }

    /** The global options. */
    public RootCommand options() {
        return root;
    }

    /** The computer. */
    public Host host() {
        return host;
    }

    /** The session of the run: profile, network, client, cache and audit trail. Made at the first call. */
    public Session session() {
        if (session == null) {
            session = new Session(this);
        }
        return session;
    }

    /** Closes the session, if one was made. */
    @Override
    public void close() {
        if (session != null) {
            session.close();
        }
    }

    /**
     * The output format of a command: the {@code --output} option, else table on a terminal when the command has a
     * table, else JSON when the command has it, else its first format.
     *
     * @param command the name of the command, for the message
     * @param formats the formats of the command, the first one being its default when it has no table nor JSON
     * @return the format to write
     * @throws CliException with {@link ExitCode#USAGE} when the option names a format that the command does not have
     */
    public OutputFormat format(String command, List<OutputFormat> formats) {
        OutputFormat chosen = root.output();
        if (chosen != null) {
            if (!formats.contains(chosen)) {
                throw new CliException(ExitCode.USAGE, "modbus " + command + " has no output " + chosen.label()
                        + ": use " + formats.stream().map(OutputFormat::label).collect(Collectors.joining(" or ")));
            }
            return chosen;
        }
        if (terminal && formats.contains(OutputFormat.TABLE)) {
            return OutputFormat.TABLE;
        }
        return formats.contains(OutputFormat.JSON) ? OutputFormat.JSON : formats.get(0);
    }
    /** Writes what is buffered: a command that runs on shows its first line. */
    public void flush() {
        outWriter().flush();
        errWriter().flush();
    }
}
