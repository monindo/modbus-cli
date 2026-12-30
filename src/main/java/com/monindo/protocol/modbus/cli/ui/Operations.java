package com.monindo.protocol.modbus.cli.ui;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The operations of the page of {@code modbus ui}. Each one is a command of the CLI with typed and bounded arguments.
 * The page names an operation and gives arguments; it never gives a command line or a path. This table is separate from
 * the tools of the MCP server: an operation here gives nothing to an agent.
 */
public final class Operations {

    /** What an operation does. */
    public enum Effect {
        /** It changes nothing; it runs with the read-only lock on. */
        READ,
        /** It changes a device, after the person confirms the plan. */
        CHANGE,
        /** It changes a device in several steps: it asks while it runs, and puts values back when it stops. */
        LONG_CHANGE,
        /** It listens on an address until it is stopped. */
        SERVER,
        /** It changes files of this computer. */
        LOCAL
    }

    /** Which options of the session an operation gets. */
    public enum Reach {
        /** The target, the site and the settings. */
        TARGET,
        /** The site only. */
        SITE,
        /** Nothing. */
        NONE
    }

    /** The form of the standard output. */
    public enum Form {
        JSON, LINES, TEXT
    }

    /** The kind of an argument. */
    public enum Kind {
        TEXT, INTEGER, FLAG, LIST, CHOICE,
        /** A file that the page uploaded, or a result of a job, by its identifier. */
        FILE,
        /** A flag: the command writes a file, which the page can download. */
        RESULT,
        /** A set of certificates that {@code tls cert} made, or the file of the start, by its name. */
        TLS,
        /** The name of a new set of certificates. */
        SET,
        /** A configuration of {@code serve} that the start named, by its number. */
        SERVE
    }

    /**
     * An argument.
     *
     * @param option the option of the command, or {@code null} for an argument after the command
     * @param label the name that a person reads; for {@link Kind#RESULT}, also the start of the file name
     */
    public record Arg(String name, Kind kind, String option, String label, boolean required, List<String> choices,
            Long min, Long max, String initial, String hint) {

        /** Copies the list. */
        public Arg {
            choices = List.copyOf(choices);
        }

        Arg need() {
            return new Arg(name, kind, option, label, true, choices, min, max, initial, hint);
        }

        Arg initial(String value) {
            return new Arg(name, kind, option, label, required, choices, min, max, value, hint);
        }

        Arg hint(String text) {
            return new Arg(name, kind, option, label, required, choices, min, max, initial, text);
        }

        private Map<String, Object> json() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("name", name);
            m.put("kind", kind.name());
            m.put("option", option);
            m.put("label", label);
            m.put("required", required);
            m.put("choices", choices);
            m.put("min", min);
            m.put("max", max);
            m.put("initial", initial);
            m.put("hint", hint);
            return m;
        }
    }

    /**
     * An operation.
     *
     * @param command the command and its fixed options
     * @param alone whether the command needs a serial line for itself
     * @param typed whether the person types the name of the device, or of the thing that is replaced, to confirm
     */
    public record Operation(String name, String view, String title, List<String> command, Effect effect, Reach reach,
            Form form, boolean alone, boolean typed, String help, List<Arg> args) {

        /** Copies the lists. */
        public Operation {
            command = List.copyOf(command);
            args = List.copyOf(args);
        }

        Map<String, Object> json() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("name", name);
            m.put("view", view);
            m.put("title", title);
            m.put("command", String.join(" ", command));
            m.put("effect", effect.name());
            m.put("target", reach == Reach.TARGET);
            m.put("typed", typed);
            m.put("help", help);
            m.put("args", args.stream().map(Arg::json).toList());
            return m;
        }

        /** An argument by its name. */
        public Optional<Arg> arg(String wanted) {
            return args.stream().filter(a -> a.name().equals(wanted)).findFirst();
        }
    }

    /** The argument that each operation on the target has: the unit. */
    static final Arg UNIT = integer("unit", "--unit", "Unit", 0, 255);

    private static final Arg TIMEOUT = text("timeout", "--timeout", "Timeout");
    private static final Arg RETRIES = integer("retries", "--retries", "Retries", 0, 5);
    private static final Arg REGISTER_WRITES = choice("registerWrites", "--register-writes", "Register writes", "both",
            "single", "multiple");
    /** What names a device: one target, and its settings. */
    private static final List<Arg> DEVICE = List.of(
            text("tcp", "--tcp", "Modbus TCP").hint("Such as 192.0.2.10, or 192.0.2.10:502"),
            text("tls", "--tls", "Modbus/TCP Security"),
            text("serial", "--serial", "Serial port"), text("rtuTcp", "--rtu-tcp", "RTU over TCP"),
            text("asciiTcp", "--ascii-tcp", "ASCII over TCP"), text("rtuUdp", "--rtu-udp", "RTU over UDP"),
            choice("mode", "--mode", "Mode", "rtu", "ascii"), text("baud", "--baud", "Speed"),
            choice("parity", "--parity", "Parity", "even", "odd", "none"),
            choice("dataBits", "--data-bits", "Data bits", "8", "7"),
            choice("stopBits", "--stop-bits", "Stop bits", "1", "2"),
            choice("halfDuplex", "--half-duplex", "RS-485 switching", "automatic", "driver", "rts"),
            arg("certificates", Kind.TLS, "--tls-files", "Certificates"), UNIT, TIMEOUT, RETRIES, REGISTER_WRITES,
            flag("readOnly", "--read-only", "Read-only"));
    /** Not a command: the arguments of a device that the person types in the page. The desk uses it. */
    static final Operation CONNECT = new Operation("connect", "site", "Connect to a device", List.of(), Effect.LOCAL,
            Reach.NONE, Form.TEXT, false, false, "Give one address, or a serial port in the options", DEVICE);

    private static final String TYPES = "bool int16 uint16 int32 uint32 int64 uint64 float32 float64 string";
    private static final Arg TYPE = choice("type", "--type", "Type", TYPES.split(" "));
    private static final Arg ORDER = choice("order", "--order", "Word order", "abcd", "cdab", "badc", "dcba");
    private static final Arg SCALE = text("scale", "--scale", "Scale");
    private static final Arg OFFSET = text("offset", "--offset", "Offset");
    private static final Arg LENGTH = integer("length", "--length", "Text length (registers)", 1, 125);
    private static final Arg COUNT = integer("count", "--count", "Values", 1, 2000);
    private static final Arg POINTS = list("points", null, "Points or addresses")
            .hint("Names of the map, or addresses such as hr:100 or 40101");
    private static final Arg TABLE = choice("table", null, "Table", "hr", "ir", "coil", "di").need().initial("hr");
    private static final Arg SNAPSHOT = file("snapshot", null, "Snapshot").need();

    private static final Arg LISTEN = text("listen", "--listen", "Listen on")
            .hint("Address and port, such as 127.0.0.1:1502. Default: this computer only");
    private static final Arg ALLOW_FROM = list("allowFrom", "--allow-from", "Clients that may connect")
            .hint("Addresses or subnets. Needed when the address is not on this computer only");
    private static final Arg ALLOW_WRITE = list("allowWrite", "--allow-write", "Clients that may write")
            .hint("Empty: every write is refused");
    private static final Arg ALLOW_ROLE = list("allowWriteRole", "--allow-write-role", "Roles that may write")
            .hint("Roles of client certificates. Needs certificates");
    private static final Arg DURATION = text("duration", "--duration", "Stop after").hint("Such as 30s, 10m or 8h");
    private static final Arg SERVER_TLS = arg("tls", Kind.TLS, "--tls-files", "Certificates");
    /** Runs the server on the serial line of the current target. */
    static final Arg ON_LINE = arg("line", Kind.FLAG, "--serial", "On the serial line of the current target");

    private static final Arg AGENT = choice("agent", "--agent", "Agent", "auto", "claude", "generic");
    private static final Arg SCOPE = choice("scope", "--scope", "Where", "project", "user");
    private static final Arg SKILLS = list("skills", null, "Skills").hint("Empty: all");
    private static final Arg SKILLS_FORCE = flag("force", "--force", "Also replace or delete changed files");
    private static final Arg PREVIEW = flag("preview", "--dry-run", "Preview only");
    private static final Arg DESCRIPTION = text("description", "--description", "Description")
            .hint("One line, at most 200 characters");
    private static final Arg SITE = text("site", null, "Site").need();

    /** Every operation, in the order of the views. */
    public static final List<Operation> ALL = List.of(
            // Device
            read("doctor", "checks", "Check the setup", "Settings, certificates, connection and one read").only(),
            read("ping", "device", "Answer time", "Time reads of holding register 0",
                    integer("count", "--count", "Reads", 1, 100)).build(),
            read("identify", "device", "Identify", "Vendor, product and revision").build(),
            read("scan units", "site", "Find units", "Read register 0 of each unit id",
                    text("units", "--units", "Units").initial("1-10"), pause()).build(),
            read("survey", "site", "Site report", "Find the units, identify them and make a report",
                    text("units", "--units", "Units").initial("1-10"),
                    flag("addresses", "--addresses", "Also scan the addresses"),
                    integer("to", "--to", "Last address", 0, 65535), result("report", "--report", "survey.html",
                            "HTML report")).build(),
            read("audit health", "site", "Line quality", "Lost answers and answer times of each unit",
                    text("units", "--units", "Units"), integer("count", "--count", "Reads of each unit", 1, 1000))
                    .build(),
            // Points
            read("read", "points", "Read", "Typed values of points or addresses", POINTS, TYPE, ORDER, SCALE, OFFSET,
                    LENGTH, COUNT).build(),
            change("write", "points", "Write", "Write a value. It is sent once", List.of(
                    text("point", null, "Point or address").need(), list("values", null, "Value").need(), TYPE, ORDER,
                    SCALE, OFFSET, LENGTH, COUNT.hint("Consecutive values"),
                    flag("multiple", "--multiple", "Always use function 16"))),
            // Registers
            read("dump", "registers", "Read a range", "The raw items of one table", TABLE,
                    integer("from", "--from", "First address", 0, 65535).initial("0"),
                    integer("count", "--count", "Items", 1, 65536).initial("50"),
                    flag("interpret", "--interpret", "Show as each type")).build(),
            read("scan addresses", "registers", "Find addresses", "Which addresses the unit lets a client read",
                    choice("table", "--table", "Table", "hr", "ir", "coil", "di"),
                    integer("from", "--from", "First address", 0, 65535),
                    integer("to", "--to", "Last address", 0, 65535).initial("999"), pause()).build(),
            change("mask-write", "registers", "Change bits", "Set and clear bits of one holding register", List.of(
                    text("point", null, "Register").need().hint("A name, or hr:100"),
                    list("set", "--set", "Bits to set").hint("0 to 15"),
                    list("clear", "--clear", "Bits to clear").hint("0 to 15"),
                    text("and", "--and", "AND mask").hint("In place of the bits"),
                    text("or", "--or", "OR mask").hint("In place of the bits"))),
            read("fifo", "registers", "Read a queue", "Function 24", integer("address", null, "Address", 0, 65535)
                    .need()).build(),
            read("file get", "registers", "Read a file record", "Function 20", integer("file", null, "File", 1, 65535)
                    .need(), integer("record", null, "First record", 0, 9999).need(),
                    integer("length", null, "Registers", 1, 124).need()).build(),
            change("file put", "registers", "Write a file record", "Function 21", List.of(
                    integer("file", null, "File", 1, 65535).need(),
                    integer("record", null, "First record", 0, 9999).need(),
                    list("values", null, "Registers").need())),
            // Watch
            read("watch", "watch", "Watch", "Poll points and show each change", POINTS, TYPE, ORDER, SCALE, OFFSET,
                    LENGTH, COUNT, text("poll", "--poll", "Every").initial("1s"), DURATION,
                    integer("changes", "--changes", "Stop after this many changes", 1, 1_000_000)).lines(),
            // Point map
            site("map check", "map", "Check a map", Effect.READ, Reach.NONE, Form.JSON, "Problems with their lines",
                    file("file", null, "Point map (CSV)").need()),
            site("map diff", "compare", "Compare two maps", Effect.READ, Reach.NONE, Form.JSON, "Added, removed, changed",
                    file("old", null, "Old map").need(), file("new", null, "New map").need()),
            site("map import", "map", "Use a map", Effect.LOCAL, Reach.SITE, Form.JSON,
                    "Replace the point map of the site", file("file", null, "Point map (CSV)").need()),
            site("map export", "map", "Export the map", Effect.READ, Reach.SITE, Form.TEXT, "The map as CSV",
                    result("save", "--file", "points.csv", "As a file").initial("true")),
            // Compare
            read("snapshot", "compare", "Take a snapshot", "The raw items, to compare or write back later",
                    list("ranges", "--range", "Ranges").hint("Such as hr:0-99. Empty: the points of the map"),
                    result("save", "--file", "snapshot.json", "As a file").initial("true")).build(),
            read("diff", "compare", "Compare", "Two snapshots, or a snapshot and the device", SNAPSHOT,
                    file("other", null, "Second snapshot"), flag("live", "--live", "With the device now")).build(),
            typed("restore", "compare", "Write a snapshot back", "Coils and holding registers that differ",
                    List.of(SNAPSHOT)),
            // Diagnostics
            read("diag counters", "diagnostics", "Counters", "The diagnostic counters of a serial device").build(),
            read("diag status", "diagnostics", "Status", "Exception status and diagnostic register").build(),
            read("diag echo", "diagnostics", "Echo", "The device returns the data").build(),
            typed("diag control", "diagnostics", "Control", "Restart, listen-only mode, or clear the counters",
                    List.of(choice("action", "--action", "Action", "restart", "listen-only", "clear-counters",
                            "clear-overrun").need())),
            typed("raw", "diagnostics", "User-defined function", "Send a request that you write yourself", List.of(
                    integer("function", null, "Function code", 1, 127).need(),
                    text("data", null, "Data").hint("Hexadecimal"))),
            // Checks
            read("probe", "conformance", "Check the reads", "Each read function, on a test bench",
                    list("ranges", "--range", "Also read").hint("Such as hr:0-99"),
                    text("record", "--file-record", "File record").hint("Such as 4:0:2"),
                    integer("fifo", "--fifo", "Queue at address", 0, 65535),
                    result("report", "--file", "probe.json", "Report").initial("true")).only(),
            new Operation("probe-write plan", "conformance", "Points that can be written", List.of("probe-write"),
                    Effect.READ, Reach.TARGET, Form.JSON, true, false, "It sends nothing", List.of(UNIT)),
            new Operation("probe-write", "conformance", "Check the writes", List.of("probe-write"), Effect.LONG_CHANGE,
                    Reach.TARGET, Form.JSON, true, true, "The values change several times, then go back. On a test "
                            + "bench only", List.of(UNIT, list("points", "--point", "Points"),
                            list("ranges", "--range", "Ranges").hint("Such as hr:10-11"),
                            result("report", "--file", "probe-write.json", "Report").initial("true"))),
            // Changes
            site("audit log", "changes", "Audit trail", Effect.READ, Reach.NONE, Form.JSON,
                    "Every change that this computer sent", text("session", "--session", "Session"),
                    integer("last", "--last", "Newest lines", 1, 100_000).initial("200")),
            change("undo", "changes", "Undo", "Write back what a session changed", List.of(
                    text("session", "--session", "Session").hint("Empty: the last one"))),
            new Operation("checkout", "checks", "Checkout", List.of("checkout"), Effect.LONG_CHANGE, Reach.TARGET,
                    Form.JSON, false, false, "Command points, check what follows, write the values back", List.of(UNIT,
                            file("plan", null, "Checkout plan (YAML)").need(),
                            result("report", "--report", "checkout.html", "HTML report").initial("true"),
                            result("junit", "--junit", "checkout.xml", "JUnit file"))),
            // Servers
            new Operation("sim", "simulate", "Simulated device", List.of("sim"), Effect.SERVER, Reach.SITE, Form.TEXT, false,
                    false, "Be a device: a boiler room, a file, the point map or a snapshot", List.of(UNIT,
                            file("file", "--file", "Simulation file (YAML)"),
                            flag("map", "--map", "The point map of the site"),
                            file("from", "--from", "Snapshot"), LISTEN, ALLOW_FROM, ALLOW_WRITE, SERVER_TLS,
                            ALLOW_ROLE, ON_LINE, DURATION)),
            new Operation("serve check", "simulate", "Check a configuration", List.of("serve", "--check"),
                    Effect.LOCAL, Reach.SITE, Form.JSON, false, false, "Read each source once. This starts its "
                            + "programs", List.of(UNIT, arg("config", Kind.SERVE, null, "Configuration").need())),
            new Operation("serve", "simulate", "Serve a configuration", List.of("serve"), Effect.SERVER, Reach.SITE, Form.TEXT,
                    false, false, "Publish values of programs, files and HTTP. This starts its programs", List.of(
                            UNIT, arg("config", Kind.SERVE, null, "Configuration").need(), LISTEN, ALLOW_FROM,
                            ALLOW_WRITE, SERVER_TLS, ALLOW_ROLE, ON_LINE, DURATION,
                            flag("reload", "--watch-config", "Load the file again when it changes"),
                            text("metrics", "--metrics", "Metrics on").hint("Address and port. No authentication"),
                            list("metricsFrom", "--metrics-allow-from", "Clients that may read the metrics"))),
            new Operation("gateway run", "simulate", "Gateway", List.of("gateway", "run"), Effect.SERVER, Reach.TARGET,
                    Form.TEXT, true, false, "Forward TCP clients to the current target", List.of(
                            text("units", "--units", "Units").need().initial("1-10"), LISTEN, ALLOW_FROM, ALLOW_WRITE,
                            arg("listenTls", Kind.TLS, "--listen-tls", "Certificates"), ALLOW_ROLE, DURATION)),
            // Settings
            site("site list", "settings", "Sites", Effect.READ, Reach.NONE, Form.JSON, "The saved sites"),
            site("site show", "settings", "Site", Effect.READ, Reach.NONE, Form.JSON, "The settings of a site", SITE),
            site("site add", "settings", "Add a site", Effect.LOCAL, Reach.NONE, Form.JSON, "Save a target", withTarget(SITE,
                    DESCRIPTION, flag("force", "--force", "Replace the site"))),
            site("site set", "site", "Save the settings", Effect.LOCAL, Reach.NONE, Form.JSON,
                    "The rest of the profile stays", SITE, UNIT, TIMEOUT, RETRIES, REGISTER_WRITES, DESCRIPTION,
                    list("devices", "--device", "Names of units").hint("Such as 2=meter")),
            site("site use", "settings", "Make default", Effect.LOCAL, Reach.NONE, Form.JSON,
                    "The commands use it without --site", text("site", null, "Site"),
                    flag("none", "--none", "No default site")),
            site("site remove", "settings", "Remove a site", Effect.LOCAL, Reach.NONE, Form.JSON,
                    "Delete the profile", SITE),
            site("tls cert", "settings", "Test certificates", Effect.LOCAL, Reach.NONE, Form.JSON,
                    "For tests, not for a plant", arg("set", Kind.SET, null, "Name of the set").need(),
                    list("server", "--server", "Server names or addresses"),
                    list("client", "--client", "Clients").hint("NAME or NAME=ROLE"),
                    integer("days", "--days", "Days", 1, 3650).initial("365")),
            site("skills list", "settings", "Agent skills", Effect.READ, Reach.NONE, Form.JSON, "Shipped, installed"),
            site("skills show", "settings", "Skill", Effect.READ, Reach.NONE, Form.TEXT, "The text of a skill",
                    text("skill", null, "Skill").need(), text("file", null, "File")),
            site("skills install", "settings", "Install skills", Effect.LOCAL, Reach.NONE, Form.JSON, "", SKILLS,
                    AGENT, SCOPE, SKILLS_FORCE, PREVIEW),
            site("skills update", "settings", "Update skills", Effect.LOCAL, Reach.NONE, Form.JSON, "", SKILLS, AGENT,
                    SCOPE, SKILLS_FORCE, PREVIEW),
            site("skills remove", "settings", "Remove skills", Effect.LOCAL, Reach.NONE, Form.JSON, "", SKILLS, AGENT,
                    SCOPE, SKILLS_FORCE, PREVIEW),
            site("completion", "settings", "Shell completion", Effect.READ, Reach.NONE, Form.TEXT, "The script",
                    choice("shell", null, "Shell", "bash", "zsh", "fish", "powershell").need().initial("bash")),
            site("describe", "settings", "Command reference", Effect.READ, Reach.NONE, Form.JSON,
                    "Every command and option"),
            new Operation("describe page", "settings", "Reference page", List.of("describe", "--output=md"),
                    Effect.READ, Reach.NONE, Form.TEXT, false, false, "", List.of(
                            choice("page", "--page", "Page", "commands", "limits").need().initial("limits"))),
            site("version", "settings", "Versions", Effect.READ, Reach.NONE, Form.JSON, ""));

    private Operations() {
    }

    /** An operation by its name. */
    public static Optional<Operation> find(Object name) {
        return ALL.stream().filter(o -> o.name().equals(name)).findFirst();
    }

    // ---- short forms of the table

    /** A read of the target before its last choice. */
    private record Read(Operation base) {

        /** One of several on a serial line. */
        Operation build() {
            return base;
        }

        /** Alone on a serial line. */
        Operation only() {
            return new Operation(base.name(), base.view(), base.title(), base.command(), base.effect(), base.reach(),
                    base.form(), true, false, base.help(), base.args());
        }

        /** One line of output for each value. */
        Operation lines() {
            return new Operation(base.name(), base.view(), base.title(), base.command(), base.effect(), base.reach(),
                    Form.LINES, false, false, base.help(), base.args());
        }
    }

    private static Read read(String command, String view, String title, String help, Arg... args) {
        return new Read(new Operation(command, view, title, List.of(command.split(" ")), Effect.READ, Reach.TARGET,
                Form.JSON, false, false, help, withUnit(Arrays.asList(args))));
    }

    private static Operation change(String command, String view, String title, String help, List<Arg> args) {
        return new Operation(command, view, title, List.of(command.split(" ")), Effect.CHANGE, Reach.TARGET, Form.JSON,
                false, false, help, withUnit(args));
    }

    private static Operation typed(String command, String view, String title, String help, List<Arg> args) {
        return new Operation(command, view, title, List.of(command.split(" ")), Effect.CHANGE, Reach.TARGET, Form.JSON,
                false, true, help, withUnit(args));
    }

    private static Operation site(String command, String view, String title, Effect effect, Reach reach, Form form,
            String help, Arg... args) {
        boolean typed = command.equals("site remove");
        return new Operation(command, view, title, List.of(command.split(" ")), effect, reach, form, false, typed, help,
                Arrays.asList(args));
    }

    private static List<Arg> withUnit(List<Arg> args) {
        List<Arg> all = new ArrayList<>(args);
        all.add(UNIT);
        return all;
    }

    private static Arg pause() {
        return text("pause", "--pause", "Pause").hint("Between two requests, such as 20ms");
    }

    private static Arg arg(String name, Kind kind, String option, String label) {
        return new Arg(name, kind, option, label, false, List.of(), null, null, null, null);
    }

    private static Arg[] withTarget(Arg first, Arg... last) {
        List<Arg> all = new ArrayList<>(List.of(first));
        all.addAll(DEVICE);
        all.addAll(List.of(last));
        return all.toArray(Arg[]::new);
    }

    private static Arg text(String name, String option, String label) {
        return arg(name, Kind.TEXT, option, label);
    }

    private static Arg list(String name, String option, String label) {
        return arg(name, Kind.LIST, option, label);
    }

    private static Arg flag(String name, String option, String label) {
        return arg(name, Kind.FLAG, option, label);
    }

    private static Arg file(String name, String option, String label) {
        return arg(name, Kind.FILE, option, label);
    }

    /** The file name is in {@code choices}. */
    private static Arg result(String name, String option, String file, String label) {
        return new Arg(name, Kind.RESULT, option, label, false, List.of(file), null, null, null, null);
    }

    private static Arg integer(String name, String option, String label, long min, long max) {
        return new Arg(name, Kind.INTEGER, option, label, false, List.of(), min, max, null, null);
    }

    private static Arg choice(String name, String option, String label, String... choices) {
        return new Arg(name, Kind.CHOICE, option, label, false, List.of(choices), null, null, null, null);
    }
}
