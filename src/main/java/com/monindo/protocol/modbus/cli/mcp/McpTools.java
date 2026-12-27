package com.monindo.protocol.modbus.cli.mcp;

import com.monindo.protocol.modbus.cli.output.Text;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** The tools: each one is a command of the CLI. No tool takes a target or a file name. Public for the explorer. */
public final class McpTools {

    private McpTools() {
    }

    /** The kind of an argument. */
    public enum Kind {
        STRING, INTEGER, BOOLEAN, LIST
    }

    /** An argument: {@code option} is {@code null} for the arguments after the command. */
    public record Arg(String name, Kind kind, String option, boolean required, String description) {
    }

    /** A tool. */
    public record Tool(String name, List<String> command, String description, List<Arg> args) {
        /** Copies the lists. */
        public Tool {
            command = List.copyOf(command);
            args = List.copyOf(args);
        }
    }

    private static final Arg UNIT = new Arg("unit", Kind.INTEGER, "--unit", false,
            "Unit id, 0 to 255. Give it only to choose another unit: it also replaces the unit of the points of the "
                    + "map. Without it: the unit of the server options, else of the point, else of the site profile.");
    private static final Arg POINTS = new Arg("points", Kind.LIST, null, false,
            "Names of the point map, or zero-based addresses such as hr:100 (tables: coil, di, ir, hr). Without them, "
                    + "every point of the map.");

    private static Arg units(String without) {
        return new Arg("units", Kind.STRING, "--units", false, "Unit ids, such as 1-10,20. Without it, " + without
                + ".");
    }

    static final List<Tool> TOOLS = List.of(
            tool("doctor", "Check the settings, the TLS certificates, the connection and one read of the target, and "
                    + "say how to fix each failure. Use it first when a target does not answer.", UNIT),
            tool("scan units", "Find the units behind the target: read holding register 0 of each unit id and list the "
                    + "units that answer. An exception response is an answer too, except 10 and 11 of a gateway. It "
                    + "sends one request for each unit id, so keep the range small on a site in operation.",
                    units("1-247")),
            tool("scan addresses", "Find the addresses that one unit lets a client read. It sends many requests, one "
                    + "at a time, and stops after 5000. It does not tell what an address means.", UNIT,
                    new Arg("table", Kind.STRING, "--table", false, "coil, di, ir or hr. Without it, all four."),
                    new Arg("from", Kind.INTEGER, "--from", false, "First address, zero-based. Default 0."),
                    new Arg("to", Kind.INTEGER, "--to", false, "Last address, zero-based. Default 999.")),
            tool("identify", "Read the identification objects of a unit (function 43/14) and, on a serial line, its "
                    + "server ID (function 17). Many devices have neither.", UNIT),
            tool("ping", "Time four reads of holding register 0 of a unit. An exception response is also an answer: "
                    + "the device is there. For lost answers over more reads, use audit_health.", UNIT),
            tool("read", "Read typed values: points of the map by name, or addresses. Modbus carries no types: for an "
                    + "address, a wrong type or order gives a wrong number and no error. type, order and scale are for "
                    + "addresses only; with a name of the map the call fails, because the map gives them. For raw "
                    + "items of a range, use dump.", UNIT, POINTS,
                    new Arg("type", Kind.STRING, "--type", false, "bool, int16, uint16, int32, uint32, int64, uint64, "
                            + "float32, "
                            + "float64 or string. Default: bool for coil and di, else uint16."),
                    new Arg("order", Kind.STRING, "--order", false, "Word and byte order: abcd, cdab, badc or dcba. "
                            + "Default abcd."),
                    new Arg("scale", Kind.STRING, "--scale", false, "Factor: value = raw * scale."),
                    new Arg("count", Kind.INTEGER, "--count", false, "Consecutive values of the type, 1 to 2000. "
                            + "Default 1.")),
            tool("dump", "Read a range of one table and give the raw items, without types. A block that the device "
                    + "refuses is reported, and the others are read. For typed values, use read.", UNIT,
                    new Arg("table", Kind.STRING, null, true, "coil, di, ir or hr."),
                    new Arg("from", Kind.INTEGER, "--from", false, "First address, zero-based. Default 0."),
                    new Arg("count", Kind.INTEGER, "--count", false, "Number of items, 1 to 65536. Default 10.")),
            new Tool("watch", List.of("watch"), "Poll points once a second for some seconds and give one line for each "
                    + "change. The call returns when the time is over. For one value, use read.",
                    List.of(UNIT, POINTS, new Arg("seconds", Kind.INTEGER, null, false, "1 to 60, default 10."))),
            tool("survey", "Find the units behind the target and read their identification, in one call: scan_units "
                    + "and identify together. With addresses it also scans the readable addresses 0 to 999 of each "
                    + "unit, which sends many more requests.", units("1-247"),
                    new Arg("addresses", Kind.BOOLEAN, "--addresses", false, "Also scan the readable addresses.")),
            tool("snapshot", "Read the raw items of the points of the map, or of ranges, as one document to compare "
                    + "later. It writes no file. For typed values, use read.",
                    new Arg("ranges", Kind.LIST, "--range", false, "Ranges such as hr:0-99. Without them, the points "
                            + "of the map.")),
            tool("audit health", "Read one register of each unit 10 times and report lost answers and answer times. "
                    + "Use it for answers that are lost or slow from time to time.",
                    units("the units of the point map, else the unit of the target")),
            tool("audit log", "Show the changes that the modbus command sent from this computer. Changes by other "
                    + "masters are not in it. It sends nothing to the device.",
                    new Arg("last", Kind.INTEGER, "--last", false, "The newest N lines. Default 50.")),
            tool("probe", "Check how the command works with one unit: each read function, and the points of the map. It "
                    + "changes no value. It writes a report to a file in the directory of this server. The report "
                    + "holds the address, the point names and the values of the device. It is sent to nobody: a "
                    + "person decides that.", UNIT));

    /** The one tool that changes a device; served only with {@code --allow-write}. */
    static final Tool WRITE = tool("write", "Write a value to a point of the map. This changes real equipment. Only "
            + "the points that the site profile lists for agents are accepted, inside their limits; any other write is "
            + "refused, and a refusal is final. The write is sent once and never retried: after a timeout, read the "
            + "point to know its value.",
            new Arg("point", Kind.STRING, null, true, "Name of the point in the map."),
            new Arg("values", Kind.LIST, null, true, "The value in the units of the point; more for consecutive "
                    + "items. on or off for a coil."));

    private static Tool tool(String command, String description, Arg... args) {
        return new Tool(command.replace(' ', '_'), List.of(command.split(" ")), description, List.of(args));
    }

    /** A read tool by its name. */
    public static Optional<Tool> find(String name) {
        return TOOLS.stream().filter(t -> t.name().equals(name)).findFirst();
    }

    static List<Object> list(boolean writes) {
        List<Object> tools = new ArrayList<>();
        List<Tool> served = new ArrayList<>(TOOLS);
        if (writes) {
            served.add(WRITE);
        }
        for (Tool t : served) {
            Map<String, Object> properties = new LinkedHashMap<>();
            List<String> required = new ArrayList<>();
            for (Arg a : t.args()) {
                Map<String, Object> p = new LinkedHashMap<>();
                p.put("type", switch (a.kind()) {
                    case STRING -> "string";
                    case INTEGER -> "integer";
                    case BOOLEAN -> "boolean";
                    case LIST -> "array";
                });
                if (a.kind() == Kind.LIST) {
                    p.put("items", Map.of("type", "string"));
                }
                p.put("description", a.description());
                properties.put(a.name(), p);
                if (a.required()) {
                    required.add(a.name());
                }
            }
            Map<String, Object> schema = new LinkedHashMap<>();
            schema.put("type", "object");
            schema.put("properties", properties);
            schema.put("required", required);
            schema.put("additionalProperties", false);
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("name", t.name());
            m.put("description", t.description());
            m.put("inputSchema", schema);
            m.put("annotations", t == WRITE ? Map.of("readOnlyHint", false, "destructiveHint", true)
                    : Map.of("readOnlyHint", true));
            tools.add(m);
        }
        return tools;
    }

    /**
     * The command line of a call, after the options of the server. A value is never an option of its own.
     *
     * @throws IllegalArgumentException for an argument that the tool does not have, or of the wrong kind
     */
    public static List<String> arguments(Tool tool, Object arguments) {
        Map<?, ?> given = arguments == null ? Map.of() : arguments instanceof Map<?, ?> m ? m : null;
        if (given == null) {
            throw new IllegalArgumentException("arguments is an object");
        }
        for (Object key : given.keySet()) {
            if (tool.args().stream().noneMatch(a -> a.name().equals(key))) {
                throw new IllegalArgumentException("unknown argument '" + Text.escape(String.valueOf(key)) + "'");
            }
        }
        List<String> line = new ArrayList<>(tool.command());
        List<String> positional = new ArrayList<>();
        for (Arg a : tool.args()) {
            Object v = given.get(a.name());
            if (v == null) {
                if (a.required()) {
                    throw new IllegalArgumentException(a.name() + " is needed");
                }
                continue;
            }
            boolean right = switch (a.kind()) {
                case STRING -> v instanceof String;
                case INTEGER -> v instanceof Number && String.valueOf(v).matches("-?[0-9]{1,9}");
                case BOOLEAN -> v instanceof Boolean;
                case LIST -> v instanceof List<?> l && l.size() <= 1000 && l.stream().allMatch(String.class::isInstance);
            };
            if (!right) {
                throw new IllegalArgumentException(a.name() + " has the wrong type");
            }
            if (a.name().equals("seconds")) {
                continue;
            }
            List<?> values = v instanceof List<?> l ? l : List.of(v);
            if (a.option() == null) {
                values.forEach(x -> positional.add(String.valueOf(x)));
            } else if (a.kind() == Kind.BOOLEAN) {
                if ((Boolean) v) {
                    line.add(a.option());
                }
            } else {
                values.forEach(x -> line.add(a.option() + "=" + x));
            }
        }
        if (tool.name().equals("watch")) {
            Object s = given.get("seconds");
            int seconds = s == null ? 10 : Integer.parseInt(String.valueOf(s));
            if (seconds < 1 || seconds > 60) {
                throw new IllegalArgumentException("seconds: 1 to 60");
            }
            line.add("--duration=" + seconds + "s");
            // One JSON line for each value.
            line.add("--output=jsonl");
        }
        if (!positional.isEmpty()) {
            line.add("--");
            line.addAll(positional);
        }
        return line;
    }
}
