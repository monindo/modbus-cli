package com.monindo.protocol.modbus.cli.command;

import com.monindo.protocol.modbus.ModbusConnectionException;
import com.monindo.protocol.modbus.ModbusException;
import com.monindo.protocol.modbus.ModbusExceptionResponse;
import com.monindo.protocol.modbus.ModbusTimeoutException;
import com.monindo.protocol.modbus.cli.BuildInfo;
import com.monindo.protocol.modbus.cli.CliException;
import com.monindo.protocol.modbus.cli.Context;
import com.monindo.protocol.modbus.cli.ExitCode;
import com.monindo.protocol.modbus.cli.Session;
import com.monindo.protocol.modbus.cli.config.SecureFiles;
import com.monindo.protocol.modbus.cli.config.Target;
import com.monindo.protocol.modbus.cli.json.Json;
import com.monindo.protocol.modbus.cli.output.Table;
import com.monindo.protocol.modbus.cli.output.Text;
import com.monindo.protocol.modbus.client.ClientTolerance;
import com.monindo.protocol.modbus.client.ModbusClient;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.function.Function;

/**
 * The report of the checks of one unit: it sends the requests one at a time, keeps the outcome of each check, and writes
 * the file, the table and the text at the end. The report holds the address, the names and the values of the device.
 * Not thread-safe.
 */
final class ProbeReport {

    /** Where the user can send a report. */
    static final String MAIL = "dev@monindo.com";
    /** The longest text of a device or of a reason in a report, in characters. */
    static final int MAX_TEXT = 300;

    /** The answer is one that the standard permits. */
    static final String PASS = "pass";
    /** The device needs a known variant, and the command works with it. */
    static final String VARIANT = "variant";
    /** A difference to investigate, in the device or in the command. */
    static final String FAIL = "fail";
    /** The device does not have the function. */
    static final String NOT_APPLICABLE = "not-applicable";
    /** No answer: it says nothing on the function. */
    static final String NO_ANSWER = "no-answer";

    private static final Duration ANOMALY_WAIT = Duration.ofSeconds(2);
    private static final SecureRandom RANDOM = new SecureRandom();

    /**
     * The answer to one request: a value or a failure.
     *
     * @param value the value; {@code null} after a failure
     * @param failure the failure, or {@code null}
     */
    record Answer<T>(T value, ModbusException failure) {

        boolean ok() {
            return failure == null;
        }

        /** The code of an exception response, else 0. */
        int code() {
            return failure instanceof ModbusExceptionResponse e ? e.exceptionCode().value() : 0;
        }
    }

    /**
     * What a check found.
     *
     * @param outcome one of the outcomes above
     * @param actual the answer, in a few words
     * @param reason what it means for the user; empty if there is nothing to say
     */
    record Verdict(String outcome, String actual, String reason) {

        Verdict because(String other) {
            return new Verdict(outcome, actual, other);
        }

        Verdict as(String other, String why) {
            return new Verdict(other, actual, why);
        }
    }

    private final Context context;
    private final String schema;
    private final String id = String.format("%08x", RANDOM.nextInt());
    private final String time;
    private final Path file;
    private final List<Map<String, Object>> checks = new ArrayList<>();
    private final List<Map<String, Object>> notRun = new ArrayList<>();
    private int requests;
    private int requestsBefore;
    private long started = System.nanoTime();

    /**
     * Starts a report, and checks that its file can be written, before any request.
     *
     * @param chosen the file of {@code --file}, or {@code null} for the default name in the working directory
     * @throws CliException with {@link ExitCode#INTERNAL} when the file cannot be written, with {@link ExitCode#USAGE}
     *         when it exists
     */
    ProbeReport(Context context, String command, String schema, String chosen) {
        this.context = context;
        this.schema = schema;
        this.time = context.host().clock().instant().truncatedTo(ChronoUnit.SECONDS).toString();
        String name = chosen != null ? chosen : command + "-" + time.substring(0, 10).replace("-", "") + "-" + id
                + ".json";
        this.file = context.host().directory().resolve(name).toAbsolutePath().normalize();
        if (Files.exists(file, LinkOption.NOFOLLOW_LINKS)) {
            throw new CliException(ExitCode.USAGE, "--file: " + Text.oneLine(file.toString())
                    + " exists. Give another file: a report never replaces one.");
        }
        try {
            Path directory = Optional.ofNullable(file.getParent()).orElse(file);
            Files.delete(Files.createTempFile(directory, ".modbus-", ".tmp", SecureFiles.fileAttributes(directory)));
        } catch (IOException e) {
            throw unwritable(e);
        }
        context.session().collectAnomalies();
    }

    private CliException unwritable(IOException e) {
        return new CliException(ExitCode.INTERNAL, "the report " + Text.oneLine(file.toString())
                + " cannot be written: " + SecureFiles.reason(e) + ". Give another file with --file.");
    }

    /** Sends one request. A connection that is lost is opened again for the next one. */
    <T> Answer<T> ask(Function<ModbusClient, T> request) {
        Session session = context.session();
        requests++;
        ModbusClient client;
        try {
            client = session.client();
        } catch (ModbusException e) {
            session.dropLostClient();
            return new Answer<>(null, e);
        } catch (CliException e) {
            // Such as a certificate file that is gone when the connection is opened again.
            return new Answer<>(null, new ModbusConnectionException(String.valueOf(e.getMessage())));
        }
        try {
            return new Answer<>(request.apply(client), null);
        } catch (ModbusException e) {
            session.dropLostClient();
            return new Answer<>(null, e);
        }
    }

    /** Counts requests that a helper sent inside one {@link #ask}. */
    void more(int count) {
        requests += Math.max(0, count);
    }

    /** What a failure means for a function that a device can lack. */
    static Verdict failure(ModbusException e) {
        if (e instanceof ModbusExceptionResponse r) {
            int code = r.exceptionCode().value();
            String actual = "exception " + code;
            return switch (code) {
                case 1 -> new Verdict(NOT_APPLICABLE, actual, "the device does not have the function");
                case 5, 6 -> new Verdict(NO_ANSWER, actual, "the device is busy");
                case 10, 11 -> new Verdict(NO_ANSWER, actual, "a gateway answered: the device did not");
                default -> new Verdict(FAIL, actual, "");
            };
        }
        if (e instanceof ModbusTimeoutException) {
            return new Verdict(NO_ANSWER, "no answer", "");
        }
        if (e instanceof ModbusConnectionException) {
            return new Verdict(NO_ANSWER, "connection closed", "the connection closed or could not be opened");
        }
        String reason = ClientTolerance.accepting(e).map(t -> "the client refuses this answer; an application can accept "
                + "it with ClientTolerance." + t.name()).orElse("");
        return new Verdict(FAIL, text(String.valueOf(e.getMessage())), reason);
    }

    /** Text for the report: on one line, and cut. */
    static String text(String s) {
        String line = Text.oneLine(s);
        if (line.length() <= MAX_TEXT) {
            return line;
        }
        // Not inside a character of two units.
        return line.substring(0, Character.isHighSurrogate(line.charAt(MAX_TEXT - 1)) ? MAX_TEXT - 1 : MAX_TEXT);
    }

    /**
     * Adds a check. Its requests and its time are those since the check before.
     *
     * @param target the items of the check, such as {@code hr:0}, or {@code null}
     * @param value what the device answered, as JSON data, or {@code null}
     */
    void check(String name, int function, String target, String expected, Verdict v, Object value) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("check", name);
        m.put("function", function);
        if (target != null) {
            m.put("target", target);
        }
        m.put("outcome", v.outcome());
        m.put("expected", expected);
        m.put("actual", text(v.actual()));
        if (!v.reason().isEmpty()) {
            m.put("reason", text(v.reason()));
        }
        m.put("requests", requests - requestsBefore);
        m.put("millis", (System.nanoTime() - started) / 1_000_000);
        if (value != null) {
            m.put("value", value);
        }
        checks.add(m);
        context.progress("check", m);
        next();
    }

    /** The next check starts here: the requests before belong to no check. */
    void next() {
        requestsBefore = requests;
        started = System.nanoTime();
    }

    /** Adds a check that did not run. */
    void skipped(String name, String reason) {
        notRun.add(Map.of("check", name, "reason", text(reason)));
    }

    /** Whether a check has one of the outcomes. */
    boolean any(String... outcomes) {
        return checks.stream().anyMatch(c -> List.of(outcomes).contains(c.get("outcome")));
    }

    /** Whether the device answered nothing at all. */
    boolean silent() {
        return checks.stream().allMatch(c -> NO_ANSWER.equals(c.get("outcome")));
    }

    /**
     * Writes the report file, then what the user reads.
     *
     * @param more the fields of the command, after the checks
     * @param hint a line about what to add to the message, or empty
     * @param nothing the last line: what was not sent
     */
    void finish(AnomalyCapture capture, int unit, Map<String, Object> more, boolean json, String hint,
            String nothing) {
        List<Map<String, Object>> anomalies = capture.await(context.session().anomalyIds(), ANOMALY_WAIT);
        Map<String, Object> doc = document(unit, more, anomalies);
        String content = Json.write(doc, true);
        IOException failed = null;
        try {
            SecureFiles.write(file, content + "\n");
        } catch (IOException e) {
            failed = e;
        }
        if (json) {
            context.println(content);
        } else {
            table(anomalies.size());
        }
        if (failed != null) {
            throw unwritable(failed);
        }
        context.note("report written: " + Text.oneLine(file.toString()));
        context.note("It holds the address, the names and the values of the device.");
        if (anomalies.stream().anyMatch(a -> Boolean.TRUE.equals(a.get("security")))) {
            context.note("It can show a security problem of the library. Do not publish it. Please report it as "
                    + "SECURITY.md of the project says.");
        } else {
            context.note("Please help us: send it to " + MAIL + ", also when every check passes.");
        }
        if (!hint.isEmpty()) {
            context.note(hint);
        }
        context.note(nothing);
    }

    private Map<String, Object> document(int unit, Map<String, Object> more, List<Map<String, Object>> anomalies) {
        BuildInfo build = BuildInfo.load();
        Session session = context.session();
        Map<String, Object> doc = new LinkedHashMap<>();
        doc.put("schema", schema);
        doc.put("id", id);
        doc.put("time", time);
        Map<String, Object> tool = new LinkedHashMap<>();
        tool.put("modbus-cli", build.cli());
        tool.put("modbus-common", build.common());
        tool.put("modbus-client", build.client());
        doc.put("tool", tool);
        doc.put("java", text(Runtime.version().toString()));
        doc.put("os", text(System.getProperty("os.name", "unknown")));
        doc.put("transport", transport(session.target()));
        doc.put("target", text(session.target().describe()));
        doc.put("unit", unit);
        Map<String, Object> settings = new LinkedHashMap<>();
        settings.put("timeoutMs", session.timeout().toMillis());
        settings.put("retries", session.retries());
        doc.put("settings", settings);
        doc.put("checks", checks);
        doc.put("notRun", notRun);
        doc.putAll(more);
        doc.put("anomalies", anomalies);
        return doc;
    }

    private void table(int anomalies) {
        Table t = new Table("CHECK", "TARGET", "OUTCOME", "REQUESTS", "DETAIL");
        Map<String, Integer> counts = new TreeMap<>();
        for (Map<String, Object> c : checks) {
            Object reason = c.get("reason");
            t.row(c.get("check"), c.getOrDefault("target", ""), c.get("outcome"), c.get("requests"),
                    c.get("actual") + (reason == null ? "" : ": " + reason));
            counts.merge((String) c.get("outcome"), 1, Integer::sum);
        }
        context.print(t.render());
        List<String> parts = new ArrayList<>();
        counts.forEach((k, v) -> parts.add(v + " " + k));
        context.println(String.join(", ", parts) + (anomalies > 0 ? "; " + anomalies + " anomaly reports" : ""));
        for (Map<String, Object> n : notRun) {
            context.println("not run: " + n.get("check") + ": " + n.get("reason"));
        }
    }

    private static String transport(Target target) {
        return switch (target) {
            case Target.Tcp t -> t.tls() ? "tls" : "tcp";
            case Target.Serial s -> "serial-" + s.mode().name().toLowerCase(Locale.ROOT);
            case Target.Framed f -> f.mode().name().toLowerCase(Locale.ROOT) + (f.udp() ? "-udp" : "-tcp");
        };
    }
}
