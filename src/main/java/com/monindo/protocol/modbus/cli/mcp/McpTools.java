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

    private static final Arg UNIT = new Arg("unit", Kind.INTEGER, "--unit", false, "Unit id, 0 to 255.");
    private static final Arg UNITS = new Arg("units", Kind.STRING, "--units", false, "Unit ids, such as 1-10,20.");
    private static final Arg POINTS = new Arg("points", Kind.LIST, null, false,
            "Names of the point map, or addresses such as hr:100. Without them, every point of the map.");

    static final List<Tool> TOOLS = List.of(
            tool("doctor", "Check the target: connection, unit, first reads.", UNIT),
            tool("scan units", "Find the units that answer.", UNITS),
            tool("scan addresses", "Find the addresses that a unit lets a client read.", UNIT,
                    new Arg("table", Kind.STRING, "--table", false, "coil, di, ir or hr."),
                    new Arg("from", Kind.INTEGER, "--from", false, "First address."),
                    new Arg("to", Kind.INTEGER, "--to", false, "Last address.")),
            tool("identify", "Read the identification of a unit.", UNIT),
            tool("ping", "Measure the answer time of a unit.", UNIT),
            tool("read", "Read points.", UNIT, POINTS,
                    new Arg("type", Kind.STRING, "--type", false, "For an address: int16, float32, ..."),
                    new Arg("order", Kind.STRING, "--order", false, "abcd, cdab, badc or dcba."),
                    new Arg("scale", Kind.STRING, "--scale", false, "Factor of the raw value."),
                    new Arg("count", Kind.INTEGER, "--count", false, "Consecutive values.")),
            tool("dump", "Read a range of one table.", UNIT,
                    new Arg("table", Kind.STRING, null, true, "coil, di, ir or hr."),
                    new Arg("from", Kind.INTEGER, "--from", false, "First address."),
                    new Arg("count", Kind.INTEGER, "--count", false, "Number of items.")),
            new Tool("watch", List.of("watch"), "Follow points for some seconds; one value for each change.",
                    List.of(UNIT, POINTS, new Arg("seconds", Kind.INTEGER, null, false, "1 to 60, default 10."))),
            tool("survey", "Find units and their identification.", UNITS,
                    new Arg("addresses", Kind.BOOLEAN, "--addresses", false, "Also scan the readable addresses.")),
            tool("snapshot", "Read the points of the map, or ranges.",
                    new Arg("ranges", Kind.LIST, "--range", false, "Ranges such as hr:0-99.")),
            tool("audit health", "Report lost answers and answer times of units.", UNITS),
            tool("audit log", "Show the changes that this computer sent.",
                    new Arg("last", Kind.INTEGER, "--last", false, "The newest N lines.")),
            tool("probe", "Check how a unit answers each read function.", UNIT));

    /** The one tool that changes a device; served only with {@code --allow-write}. */
    static final Tool WRITE = tool("write", "Write a value to a point of the map that the site profile lets an agent "
            + "write. Sent once.",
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
