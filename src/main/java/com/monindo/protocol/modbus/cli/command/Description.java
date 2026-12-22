package com.monindo.protocol.modbus.cli.command;

import com.monindo.protocol.modbus.cli.ExitCode;
import com.monindo.protocol.modbus.cli.config.Limits;
import com.monindo.protocol.modbus.cli.output.OutputFormat;
import com.monindo.protocol.modbus.points.Table;
import com.monindo.protocol.modbus.points.ValueType;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import picocli.CommandLine;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Model.OptionSpec;
import picocli.CommandLine.Model.PositionalParamSpec;
import picocli.CommandLine.ScopeType;

/** The description of the command tree that {@code modbus describe} writes, read from the picocli model. */
final class Description {

    private Description() {
    }

    /**
     * The whole CLI.
     *
     * @param root the root command
     * @param exitCodes every exit code
     */
    record Cli(Command root, List<Exit> exitCodes, List<Limits.Row> limits, List<String> tables,
            List<String> types) {

        /** The JSON form: schema {@code modbus-cli/describe/1}. */
        Map<String, Object> toJson() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("schema", DescribeCommand.SCHEMA);
            m.putAll(root.toJson());
            List<Object> codes = new ArrayList<>();
            for (Exit e : exitCodes) {
                Map<String, Object> c = new LinkedHashMap<>();
                c.put("code", e.code());
                c.put("name", e.name());
                c.put("meaning", e.meaning());
                codes.add(c);
            }
            m.put("exitCodes", codes);
            List<Object> rows = new ArrayList<>();
            for (Limits.Row r : limits) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("item", r.item());
                row.put("default", r.defaultValue());
                row.put("range", r.range().isEmpty() ? null : r.range());
                rows.add(row);
            }
            m.put("limits", rows);
            m.put("tables", tables);
            m.put("types", types);
            return m;
        }
    }

    /** One command: its full name ({@code modbus version}), its description, options and subcommands. */
    record Command(String name, String path, String description, String usage, List<String> outputs, String schema,
            List<Opt> options, List<Param> parameters, List<Command> commands) {

        Map<String, Object> toJson() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("name", name);
            m.put("path", path);
            m.put("description", description);
            m.put("usage", usage);
            m.put("outputs", outputs);
            m.put("outputSchema", schema);
            m.put("options", options.stream().map(Opt::toJson).toList());
            m.put("parameters", parameters.stream().map(Param::toJson).toList());
            m.put("commands", commands.stream().map(Command::toJson).toList());
            return m;
        }
    }

    /**
     * One option. {@code type} is {@code flag}, {@code enum} or {@code string}; {@code values} lists the values of an
     * enum, or the suggested values of a string.
     */
    record Opt(List<String> names, String label, String type, List<String> values, String defaultValue,
            boolean required, boolean global, String description) {

        Map<String, Object> toJson() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("names", names);
            m.put("label", label);
            m.put("type", type);
            m.put("values", values);
            m.put("default", defaultValue);
            m.put("required", required);
            m.put("global", global);
            m.put("description", description);
            return m;
        }
    }

    /** One positional parameter. */
    record Param(String label, String type, String arity, boolean required, String description) {

        Map<String, Object> toJson() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("label", label);
            m.put("type", type);
            m.put("arity", arity);
            m.put("required", required);
            m.put("description", description);
            return m;
        }
    }

    /** One exit code. */
    record Exit(int code, String name, String meaning) {
    }

    /** The description of the command tree under a root command. */
    static Cli of(CommandSpec root) {
        List<Exit> codes = new ArrayList<>();
        for (ExitCode c : ExitCode.values()) {
            codes.add(new Exit(c.code(), c.name().toLowerCase(Locale.ROOT).replace('_', '-'), c.meaning()));
        }
        List<String> tables = Arrays.stream(Table.values()).map(Table::label).toList();
        List<String> types = Arrays.stream(ValueType.values()).map(ValueType::label).toList();
        return new Cli(command(root), codes, Limits.ROWS, tables, types);
    }

    private static Command command(CommandSpec spec) {
        List<Opt> options = new ArrayList<>();
        for (OptionSpec o : spec.options()) {
            if (!o.hidden() && !o.inherited()) {
                options.add(option(o));
            }
        }
        List<Param> parameters = new ArrayList<>();
        for (PositionalParamSpec p : spec.positionalParameters()) {
            if (!p.hidden()) {
                parameters.add(new Param(p.paramLabel(), type(p.type(), p.arity().max()), p.arity().toString(),
                        p.required(), text(p.description())));
            }
        }
        Map<CommandLine, Boolean> seen = new IdentityHashMap<>();
        List<Command> commands = new ArrayList<>();
        for (CommandLine sub : spec.subcommands().values()) {
            if (seen.put(sub, Boolean.TRUE) == null && !sub.getCommandSpec().usageMessage().hidden()) {
                commands.add(command(sub.getCommandSpec()));
            }
        }
        commands.sort(Comparator.comparing(Command::name));
        List<String> outputs = List.of();
        String schema = null;
        if (spec.userObject() instanceof Documented d) {
            outputs = d.outputs().stream().map(OutputFormat::label).toList();
            schema = d.schema();
        }
        return new Command(spec.name(), spec.qualifiedName(), text(spec.usageMessage().description()), usage(spec),
                outputs, schema, options, parameters, commands);
    }

    private static Opt option(OptionSpec o) {
        String type = type(o.type(), o.arity().max());
        List<String> values = new ArrayList<>();
        if (o.type().isEnum()) {
            Arrays.stream(o.type().getEnumConstants()).map(Object::toString).forEach(values::add);
        } else if (o.completionCandidates() != null) {
            o.completionCandidates().forEach(values::add);
        }
        return new Opt(List.of(o.names()), type.equals("flag") ? null : o.paramLabel(), type, values,
                o.defaultValue(), o.required(), o.scopeType() == ScopeType.INHERIT, text(o.description()));
    }

    private static String type(Class<?> type, int maxArity) {
        if (maxArity == 0) {
            return "flag";
        }
        return type.isEnum() ? "enum" : "string";
    }

    /**
     * The synopsis of a command: its own options, {@code [GLOBAL OPTIONS]} for a subcommand, then its parameters.
     * The global options are in the table of the root command, not in each synopsis.
     */
    private static String usage(CommandSpec spec) {
        StringBuilder sb = new StringBuilder(spec.qualifiedName());
        for (OptionSpec o : spec.options()) {
            if (o.hidden() || o.inherited() || spec.parent() == null && o.scopeType() == ScopeType.INHERIT) {
                continue;
            }
            String part = o.arity().max() == 0 ? o.longestName() : o.longestName() + "=" + o.paramLabel();
            sb.append(' ').append(o.required() ? part : "[" + part + "]");
        }
        sb.append(spec.parent() == null ? " [GLOBAL OPTIONS]" : spec.subcommands().isEmpty() ? " [GLOBAL OPTIONS]"
                : "");
        for (PositionalParamSpec p : spec.positionalParameters()) {
            if (p.hidden()) {
                continue;
            }
            String label = p.paramLabel() + (p.arity().max() > 1 ? "..." : "");
            sb.append(' ').append(p.arity().min() > 0 ? label : "[" + label + "]");
        }
        if (!spec.subcommands().isEmpty()) {
            sb.append(' ').append(spec.usageMessage().synopsisSubcommandLabel());
        }
        return sb.toString();
    }

    private static String text(String[] lines) {
        return String.join(" ", lines).strip().replaceAll("\\s+", " ");
    }
}
