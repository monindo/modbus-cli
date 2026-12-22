package com.monindo.protocol.modbus.cli.command;

import com.monindo.protocol.modbus.UnitId;
import com.monindo.protocol.modbus.cli.CliException;
import com.monindo.protocol.modbus.cli.Context;
import com.monindo.protocol.modbus.cli.ExitCode;
import com.monindo.protocol.modbus.cli.config.Durations;
import com.monindo.protocol.modbus.cli.output.OutputFormat;
import com.monindo.protocol.modbus.cli.output.Table;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.concurrent.Callable;
import picocli.CommandLine.Command;
import picocli.CommandLine.Mixin;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Option;
import picocli.CommandLine.Spec;

/** {@code modbus scan}: what answers. The subcommands only read. */
@Command(name = "scan", synopsisSubcommandLabel = "COMMAND", description = "Find the units behind one target, or the "
        + "addresses that a unit lets a client read. A scan only reads, one request at a time.")
public final class ScanCommand implements Callable<Integer> {

    @Spec
    private CommandSpec spec;

    @Mixin
    private HelpOption help;

    /** Makes the command. */
    public ScanCommand(Context context) {
    }

    @Override
    public Integer call() {
        spec.commandLine().usage(spec.commandLine().getErr());
        return ExitCode.USAGE.code();
    }

    private static Duration pause(String text) {
        return Durations.parse(text).filter(d -> Durations.within(d, Duration.ZERO, Duration.ofSeconds(10)))
                .orElseThrow(() -> new CliException(ExitCode.USAGE, "--pause: 0ms to 10s"));
    }

    /** {@code modbus scan units}. */
    @Command(name = "units", description = "Read holding register 0 of each unit id of one target and list the units "
            + "that answer.")
    public static final class Units extends BaseCommand {

        @Option(names = "--units", paramLabel = "LIST", defaultValue = "1-247", description = "The unit ids, such as "
                + "1-10,20. Default: ${DEFAULT-VALUE}.")
        private String units;

        @Option(names = "--pause", paramLabel = "DURATION", defaultValue = "20ms", description = "The time between two "
                + "requests. Default: ${DEFAULT-VALUE}.")
        private String pause;

        /** Makes the command. */
        public Units(Context context) {
            super(context, "scan units");
        }

        @Override
        public Integer call() {
            OutputFormat format = format();
            List<Integer> list = Ranges.parse(units, 0, 255, "--units");
            if (list.contains(0) && context.session().target().serialFrames()) {
                throw new CliException(ExitCode.USAGE, "--units: 0 is the broadcast address of a serial line; a "
                        + "device never answers it");
            }
            List<Scans.Unit> found = Scans.units(context, list, ScanCommand.pause(pause));
            if (format == OutputFormat.TABLE) {
                Table t = new Table("UNIT", "ANSWER");
                found.forEach(u -> t.row(u.unit(), u.answer()));
                context.print(t.render());
                context.note(found.size() + " of " + list.size() + " units answered");
            } else {
                Map<String, Object> doc = document();
                doc.put("asked", list.size());
                List<Object> rows = new ArrayList<>();
                for (Scans.Unit u : found) {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("unit", u.unit());
                    m.put("answer", u.answer());
                    rows.add(m);
                }
                doc.put("units", rows);
                json(doc);
            }
            return found.isEmpty() ? ExitCode.NO_ANSWER.code() : ExitCode.SUCCESS.code();
        }
    }

    /** {@code modbus scan addresses}. */
    @Command(name = "addresses", description = "Find the addresses that one unit lets a client read, in one table or "
            + "in all four.")
    public static final class Addresses extends BaseCommand {

        @Option(names = "--table", paramLabel = "TABLE", description = "coil, di, ir or hr. Default: all four.")
        private String table;

        @Option(names = "--from", paramLabel = "ADDRESS", defaultValue = "0", description = "The first address. "
                + "Default: ${DEFAULT-VALUE}.")
        private int from;

        @Option(names = "--to", paramLabel = "ADDRESS", defaultValue = "999", description = "The last address. "
                + "Default: ${DEFAULT-VALUE}.")
        private int to;

        @Option(names = "--pause", paramLabel = "DURATION", defaultValue = "20ms", description = "The time between two "
                + "requests. Default: ${DEFAULT-VALUE}.")
        private String pause;

        /** Makes the command. */
        public Addresses(Context context) {
            super(context, "scan addresses");
        }

        @Override
        public Integer call() {
            OutputFormat format = format();
            if (from < 0 || to > 65_535 || from > to) {
                throw new CliException(ExitCode.USAGE, "--from and --to: 0 to 65535, --from not after --to");
            }
            UnitId unit = context.session().unit(OptionalInt.empty());
            Duration gap = ScanCommand.pause(pause);
            int[] requests = new int[2];
            List<Scans.Range> ranges = new ArrayList<>();
            for (com.monindo.protocol.modbus.points.Table t : table == null ? List.of(com.monindo.protocol.modbus.points.Table.values()) : List.of(DumpCommand.table(table))) {
                ranges.addAll(Scans.addresses(context, unit, t, from, to, gap, requests));
                if (requests[1] == 1) {
                    break;
                }
            }
            if (format == OutputFormat.TABLE) {
                Table out = new Table("TABLE", "FROM", "TO", "COUNT");
                ranges.forEach(r -> out.row(r.table().label(), r.from(), r.to(), r.count()));
                context.print(out.render());
                context.note(requests[0] + " requests");
            } else {
                Map<String, Object> doc = document();
                doc.put("unit", unit.value());
                doc.put("requests", requests[0]);
                doc.put("truncated", requests[1] == 1);
                List<Object> rows = new ArrayList<>();
                for (Scans.Range r : ranges) {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("table", r.table().label());
                    m.put("from", r.from());
                    m.put("to", r.to());
                    rows.add(m);
                }
                doc.put("ranges", rows);
                json(doc);
            }
            return requests[1] == 1 ? ExitCode.PARTIAL.code() : ExitCode.SUCCESS.code();
        }
    }
}
