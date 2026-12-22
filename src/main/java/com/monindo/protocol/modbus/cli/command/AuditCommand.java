package com.monindo.protocol.modbus.cli.command;

import com.monindo.protocol.modbus.cli.point.References;
import com.monindo.protocol.modbus.ModbusException;
import com.monindo.protocol.modbus.UnitId;
import com.monindo.protocol.modbus.cli.CliException;
import com.monindo.protocol.modbus.cli.Context;
import com.monindo.protocol.modbus.cli.ExitCode;
import com.monindo.protocol.modbus.cli.config.Limits;
import com.monindo.protocol.modbus.cli.output.OutputFormat;
import com.monindo.protocol.modbus.cli.output.Table;
import com.monindo.protocol.modbus.cli.output.Text;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.concurrent.Callable;
import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.Mixin;
import picocli.CommandLine.Option;
import picocli.CommandLine.Spec;

/** {@code audit}: the trail of the changes, and the health of the units behind one target. */
@Command(name = "audit", synopsisSubcommandLabel = "COMMAND", description = "Show the trail of the changes, or check "
        + "the health of units.")
public final class AuditCommand implements Callable<Integer> {

    @Spec
    private CommandLine.Model.CommandSpec spec;

    @Mixin
    private HelpOption help;

    public AuditCommand(Context context) {
    }

    @Override
    public Integer call() {
        spec.commandLine().usage(spec.commandLine().getErr());
        return ExitCode.USAGE.code();
    }

    /** {@code audit log}. */
    @Command(name = "log", description = "Show the changes that this computer sent.")
    public static final class Log extends BaseCommand {

        @Option(names = "--session", paramLabel = "ID", description = "The changes of one session.")
        private String session;

        @Option(names = "--last", paramLabel = "N", defaultValue = "50", description = "The newest N lines. Default: "
                + "${DEFAULT-VALUE}.")
        private int last;

        public Log(Context context) {
            super(context, "audit log");
        }

        @Override
        public Integer call() {
            OutputFormat format = format();
            List<Map<String, Object>> lines = Trail.read(context).stream()
                    .filter(l -> session == null || String.valueOf(l.get("session")).startsWith(session)).toList();
            lines = lines.subList(Math.max(0, lines.size() - Math.max(0, last)), lines.size());
            if (format == OutputFormat.JSON) {
                Map<String, Object> doc = document();
                doc.put("entries", lines);
                json(doc);
            } else {
                Table t = new Table("TIME", "SESSION", "COMMAND", "TARGET", "UNIT", "ADDRESS", "BEFORE", "SENT",
                        "RESULT");
                for (Map<String, Object> l : lines) {
                    String id = String.valueOf(l.get("session"));
                    t.row(cell(l, "time"), id.substring(0, Math.min(8, id.length())), cell(l, "command"),
                            cell(l, "target"), cell(l, "unit"),
                            l.get("table") == null ? "" : cell(l, "table") + ":" + cell(l, "address"),
                            cell(l, "before"), cell(l, "sent"), cell(l, "result"));
                }
                context.print(t.render());
            }
            return ExitCode.SUCCESS.code();
        }

        private static String cell(Map<String, Object> line, String key) {
            Object v = line.get(key);
            return v == null ? "" : Text.oneLine(v.toString());
        }
    }

    /** {@code audit health}. */
    @Command(name = "health", description = "Read one register of each unit several times and report lost answers and "
            + "answer times.")
    public static final class Health extends BaseCommand {

        @Option(names = "--units", paramLabel = "LIST", description = "The unit ids. Default: the units of the point "
                + "map, else --unit.")
        private String units;

        @Option(names = "--count", paramLabel = "N", defaultValue = "10", description = "The reads of each unit, 1 to "
                + "1000. Default: ${DEFAULT-VALUE}.")
        private int count;

        public Health(Context context) {
            super(context, "audit health");
        }

        @Override
        public Integer call() {
            OutputFormat format = format();
            if (count < 1 || count > 1000) {
                throw new CliException(ExitCode.USAGE, "--count: 1 to 1000");
            }
            List<Integer> list = units != null ? Ranges.parse(units, 0, 255, "--units")
                    : Points.map(context).stream().map(p -> context.session().unit(References.unit(p)).value()).distinct()
                            .sorted().toList();
            if (list.isEmpty()) {
                list = List.of(context.session().unit(OptionalInt.empty()).value());
            }
            Loops loop = new Loops(context);
            List<Object> rows = new ArrayList<>();
            Table t = new Table("UNIT", "ANSWERED", "MIN ms", "MEAN ms", "MAX ms", "PROBLEM");
            boolean bad = false;
            int silent = 0;
            for (int unit : list) {
                List<Long> times = new ArrayList<>();
                int sent = 0;
                for (; sent < count; sent++) {
                    if (sent > 0 && !loop.pause(Limits.SCAN_PAUSE)) {
                        break;
                    }
                    long t0 = System.nanoTime();
                    try {
                        Reads.items(context.session().client(), new UnitId(unit), com.monindo.protocol.modbus.points.Table.HOLDING_REGISTER, 0, 1);
                        times.add((System.nanoTime() - t0) / 1_000_000);
                    } catch (com.monindo.protocol.modbus.ModbusExceptionResponse e) {
                        times.add((System.nanoTime() - t0) / 1_000_000);
                    } catch (ModbusException e) {
                        context.trace("unit " + unit + ": " + e.getMessage());
                    }
                }
                Duration timeout = context.session().timeout();
                String problem = "";
                if (times.isEmpty()) {
                    problem = "no answer";
                    silent++;
                } else if (times.size() < sent) {
                    problem = (sent - times.size()) + " of " + sent + " answers lost";
                } else if (times.stream().mapToLong(Long::longValue).max().orElse(0) > timeout.toMillis() / 2) {
                    problem = "slow: more than half of the timeout";
                }
                bad |= !problem.isEmpty();
                var stats = times.stream().mapToLong(Long::longValue).summaryStatistics();
                Long min = times.isEmpty() ? null : stats.getMin();
                Long mean = times.isEmpty() ? null : Math.round(stats.getAverage());
                Long max = times.isEmpty() ? null : stats.getMax();
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("unit", unit);
                row.put("sent", sent);
                row.put("answered", times.size());
                row.put("minMillis", min);
                row.put("meanMillis", mean);
                row.put("maxMillis", max);
                row.put("problem", problem.isEmpty() ? null : problem);
                rows.add(row);
                t.row(unit, times.size() + "/" + sent, min == null ? "" : min, mean == null ? "" : mean,
                        max == null ? "" : max, problem);
            }
            if (format == OutputFormat.JSON) {
                Map<String, Object> doc = document();
                doc.put("units", rows);
                json(doc);
            } else {
                context.print(t.render());
            }
            if (silent == list.size()) {
                return ExitCode.NO_ANSWER.code();
            }
            return bad ? ExitCode.PARTIAL.code() : ExitCode.SUCCESS.code();
        }
    }
}
