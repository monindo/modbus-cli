package com.monindo.protocol.modbus.cli.command;

import com.monindo.protocol.modbus.cli.CliException;
import com.monindo.protocol.modbus.cli.Context;
import com.monindo.protocol.modbus.cli.ExitCode;
import com.monindo.protocol.modbus.cli.config.Durations;
import com.monindo.protocol.modbus.cli.config.Limits;
import com.monindo.protocol.modbus.cli.json.Json;
import com.monindo.protocol.modbus.cli.output.Csv;
import com.monindo.protocol.modbus.cli.output.OutputFormat;
import com.monindo.protocol.modbus.cli.output.Text;
import com.monindo.protocol.modbus.points.Point;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import picocli.CommandLine.Command;
import picocli.CommandLine.Mixin;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;

/** {@code modbus watch}: polls points and writes one line for each change. */
@Command(name = "watch", description = "Poll points and write one line for each change, until --duration, --count or "
        + "Ctrl+C. Points that are close are read in one request.")
public final class WatchCommand extends BaseCommand {

    @Mixin
    private PointOptions options;

    @Option(names = "--poll", paramLabel = "DURATION", defaultValue = "1s", description = "The time between two polls, "
            + "100ms to 1d. Default: ${DEFAULT-VALUE}.")
    private String poll;

    @Option(names = "--duration", paramLabel = "DURATION", description = "Stop after this time.")
    private String duration;

    @Option(names = "--changes", paramLabel = "N", description = "Stop after this many lines, 1 to 1000000.")
    private Integer changes;

    @Parameters(arity = "0..*", paramLabel = "POINT", description = "A point name, or table:address.")
    private List<String> points = new ArrayList<>();

    /** Makes the command. */
    public WatchCommand(Context context) {
        super(context, "watch");
    }

    @Override
    public List<OutputFormat> outputs() {
        return List.of(OutputFormat.TABLE, OutputFormat.JSONL, OutputFormat.CSV);
    }

    @Override
    public Integer call() {
        OutputFormat format = context.terminal() || context.options().output() != null ? format() : OutputFormat.JSONL;
        Duration every = Durations.parse(poll).filter(d -> Durations.within(d, Duration.ofMillis(100),
                Duration.ofDays(1))).orElseThrow(() -> new CliException(ExitCode.USAGE, "--poll: 100ms to 1d"));
        Duration total = null;
        if (duration != null) {
            total = Durations.parse(duration).filter(d -> Durations.within(d, Duration.ofMillis(100),
                    Duration.ofDays(30))).orElseThrow(() -> new CliException(ExitCode.USAGE,
                    "--duration: 100ms to 30d"));
        }
        if (changes != null && (changes < 1 || changes > 1_000_000)) {
            throw new CliException(ExitCode.USAGE, "--changes: 1 to 1000000");
        }
        List<Point> list = Points.of(context, points, options);
        Loops loop = new Loops(context);
        long end = total == null ? 0 : System.nanoTime() + total.toNanos();
        if (format == OutputFormat.CSV) {
            context.print(Csv.line(List.of("time", "point", "unit", "address", "value", "error")));
        }
        Map<Integer, String> last = new LinkedHashMap<>();
        int lines = 0;
        List<Reads.Value> values;
        while (true) {
            long started = System.nanoTime();
            Runnable turn = context.session().turn();
            try {
                values = Reads.read(context, list, Limits.MERGE_GAP);
            } finally {
                turn.run();
            }
            Instant now = context.host().clock().instant();
            context.progress("poll", Map.of("time", now.toString(), "failed",
                    values.stream().filter(v -> v.failure().isPresent()).count(), "points", values.size()));
            for (int i = 0; i < values.size(); i++) {
                Reads.Value v = values.get(i);
                String state = v.failure().map(e -> "error " + e.getMessage())
                        .orElseGet(() -> Objects.toString(v.value()));
                if (state.equals(last.put(i, state))) {
                    continue;
                }
                line(format, now, v);
                if (changes != null && ++lines >= changes) {
                    return Rows.exit(values);
                }
            }
            Duration left = every.minusNanos(System.nanoTime() - started);
            if (total != null) {
                long remaining = end - System.nanoTime();
                if (remaining <= 0) {
                    break;
                }
                left = left.toNanos() < remaining ? left : Duration.ofNanos(remaining);
            }
            if (!loop.pause(left) || total != null && System.nanoTime() >= end) {
                break;
            }
        }
        return Rows.exit(values);
    }

    private void line(OutputFormat format, Instant now, Reads.Value v) {
        String error = v.failure().map(e -> Text.oneLine(e.getMessage())).orElse(null);
        if (format == OutputFormat.TABLE) {
            context.println(now + "  " + Text.escape(v.point().name()) + "  "
                    + (error != null ? "error: " + error : Text.escape(Rows.text(v.value()))
                    + v.point().measure().map(m -> " " + Text.escape(m)).orElse("")));
        } else if (format == OutputFormat.CSV) {
            context.print(Csv.line(java.util.Arrays.asList(now, v.point().name(), v.unit(), v.point().address(),
                    Rows.text(v.value()), error)));
        } else {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("schema", schema());
            m.put("time", now.toString());
            m.putAll(Rows.json(v));
            context.println(Json.write(m, false));
        }
    }
}
