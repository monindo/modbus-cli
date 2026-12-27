package com.monindo.protocol.modbus.cli.command;

import com.monindo.protocol.modbus.ModbusTimeoutException;
import com.monindo.protocol.modbus.UnitId;
import com.monindo.protocol.modbus.cli.CliException;
import com.monindo.protocol.modbus.cli.Context;
import com.monindo.protocol.modbus.cli.ExitCode;
import com.monindo.protocol.modbus.cli.command.ProbeReport.Answer;
import com.monindo.protocol.modbus.cli.command.ProbeReport.Verdict;
import com.monindo.protocol.modbus.cli.output.OutputFormat;
import com.monindo.protocol.modbus.cli.output.Table;
import com.monindo.protocol.modbus.cli.output.Text;
import com.monindo.protocol.modbus.cli.point.References;
import com.monindo.protocol.modbus.cli.safety.Change;
import com.monindo.protocol.modbus.cli.safety.SafetyGate;
import com.monindo.protocol.modbus.points.Point;
import com.monindo.protocol.modbus.points.ValueType;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;

/**
 * {@code probe-write}: writes other values to the points and ranges that the user names, checks the effect of each write
 * function, and puts the values before back. Without a target it lists the points that can be written, and sends nothing.
 */
@Command(name = "probe-write", description = "Check the write functions of one unit, on a test bench only, and write a "
        + "report to a file. THE VALUES CHANGE: the command writes another value to each target, several times, then "
        + "puts back the value from before, also after a failure and on Ctrl+C. Without --point and --range, it lists "
        + "the points of the map that can be written, and sends nothing. The report holds the address, the names and "
        + "the values of the device. The command sends it to nobody.")
public final class ProbeWriteCommand extends BaseCommand {

    static final String SCHEMA = "modbus-probe-write/1";
    /** The schema of the list of points and of the dry run. */
    static final String PLAN_SCHEMA = "modbus-cli/probe-write-plan/1";
    /** The most targets of one run. */
    static final int MAX_TARGETS = 16;
    private static final int LOOKS = 5;
    private static final Duration LOOK_PAUSE = Duration.ofMillis(500);
    /** The shortest time that a stop waits for the way back. */
    private static final Duration STOP_WAIT = Duration.ofSeconds(60);

    @Option(names = "--point", paramLabel = "NAME", description = "Change this point of the map: a coil or a holding "
            + "register. Can be repeated.")
    private List<String> names = new ArrayList<>();

    @Option(names = "--range", paramLabel = "TABLE:FIRST-LAST", description = "Change these coils or holding registers, "
            + "such as hr:10-11. Each register is changed as a value of its own: name a value of several registers with "
            + "--point. Can be repeated.")
    private List<String> ranges = new ArrayList<>();

    @Option(names = "--file", paramLabel = "FILE", description = "The report file. Default: probe-write-<date>-<id>.json "
            + "in the working directory.")
    private String file;

    public ProbeWriteCommand(Context context) {
        super(context, "probe-write");
    }

    @Override
    public String schema() {
        return SCHEMA;
    }

    @Override
    public Integer call() {
        OutputFormat format = format();
        if (names.isEmpty() && ranges.isEmpty()) {
            return candidates(format);
        }
        SafetyGate gate = new SafetyGate(context, "probe-write");
        gate.checkAllowed();
        UnitId unit = unit();
        List<ProbeTarget> named = targets(unit);
        ProbeReport report = new ProbeReport(context, "probe-write", SCHEMA, file);
        try (AnomalyCapture capture = new AnomalyCapture(context.options().anomalyReports())) {
            context.session().client();
            List<ProbeTarget> targets = steady(report, unit, named);
            List<Change> plan = ProbeWriter.plan(unit.value(), targets);
            if (!context.options().dryRun()) {
                show(targets);
            }
            if (gate.confirmPlan(plan) == SafetyGate.Result.DRY_RUN) {
                return dryRun(format, gate, plan);
            }
            return run(format, gate, report, capture, unit, targets);
        }
    }

    private int run(OutputFormat format, SafetyGate gate, ProbeReport report, AnomalyCapture capture, UnitId unit,
            List<ProbeTarget> targets) {
        ProbeWriter writer = new ProbeWriter(context, gate, report, unit);
        CountDownLatch finished = new CountDownLatch(1);
        // On Ctrl+C, the process waits here: this thread puts the values back and writes the report.
        Runnable remove = context.session().beforeStop(() -> await(finished, writer));
        try {
            report.next();
            boolean ended = false;
            try {
                writer.run(targets);
                ended = true;
            } finally {
                if (!ended) {
                    notConfirmed(writer);
                }
            }
            Optional<String> setting = writer.registerWrites();
            setting.ifPresent(s -> report.check("register-writes", 16, null, "functions 6 and 16",
                    s.equals("both") ? new Verdict(ProbeReport.PASS, "both", "")
                            : new Verdict(ProbeReport.VARIANT, s, "the device has one of the two functions: give "
                                    + "--register-writes " + s), null));
            List<Map<String, Object>> notRestored = writer.notRestored();
            Map<String, Object> more = new LinkedHashMap<>();
            more.put("targets", targets.stream().map(ProbeWriteCommand::json).toList());
            more.put("notRestored", notRestored);
            try {
                report.finish(capture, unit.value(), more, format == OutputFormat.JSON, "",
                        "The report was not sent.");
            } catch (CliException e) {
                if (notRestored.isEmpty()) {
                    throw e;
                }
                // The values matter more than the file: exit code 6.
                context.diagnostic("error: " + e.getMessage());
            } finally {
                for (Map<String, Object> m : notRestored) {
                    context.diagnostic("NOT PUT BACK: " + m.get("target") + ", value before " + m.get("before") + ": "
                            + m.get("reason"));
                }
            }
            if (notRestored.isEmpty() && writer.auditFailure().isPresent()) {
                return ExitCode.INTERNAL.code();
            }
            return notRestored.isEmpty() && !report.any(ProbeReport.FAIL, ProbeReport.NO_ANSWER)
                    ? ExitCode.SUCCESS.code() : ExitCode.PARTIAL.code();
        } finally {
            finished.countDown();
            remove.run();
        }
    }

    private void notConfirmed(ProbeWriter writer) {
        for (String target : writer.notConfirmed()) {
            context.diagnostic("NOT PUT BACK: " + target + ": the run ended before it saw this value again");
        }
    }

    private void await(CountDownLatch finished, ProbeWriter writer) {
        context.diagnostic("stopping: the values from before are put back first");
        Duration requests = writer.stopTime();
        Duration limit = requests.compareTo(STOP_WAIT) > 0 ? requests : STOP_WAIT;
        try {
            if (!finished.await(limit.toMillis(), TimeUnit.MILLISECONDS)) {
                context.diagnostic("warning: stopped before the end, without a report: see 'audit log' and 'undo'");
                notConfirmed(writer);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static Map<String, Object> json(ProbeTarget t) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("name", ProbeReport.text(t.name));
        m.put("target", t.where());
        m.put("before", Arrays.stream(t.before()).boxed().toList());
        m.put("test", Arrays.stream(t.test()).boxed().toList());
        return m;
    }

    // ---- the targets

    private UnitId unit() {
        Optional<UnitId> own = names.isEmpty() ? Optional.empty() : point(names.get(0)).unit();
        UnitId unit = context.session().unit(own.map(u -> OptionalInt.of(u.value())).orElse(OptionalInt.empty()));
        if (unit.value() == 0) {
            throw new CliException(ExitCode.USAGE, "unit 0 can be a broadcast to every device, also behind a gateway: "
                    + "probe-write needs the unit id of one device");
        }
        return unit;
    }

    private Point point(String name) {
        return Points.map(context).stream().filter(p -> p.name().equals(name)).findFirst().orElseThrow(
                () -> new CliException(ExitCode.USAGE, "--point: '" + Text.escape(name) + "' is not a point of the "
                        + "map. For an address, use --range"));
    }

    private List<ProbeTarget> targets(UnitId unit) {
        List<ProbeTarget> targets = new ArrayList<>();
        for (String name : names) {
            Point p = point(name);
            Writes.checkWritable(p);
            if (!p.unit().map(unit::equals).orElse(true)) {
                throw new CliException(ExitCode.USAGE, Text.escape(name) + " is in unit " + p.unit().get().value()
                        + ": one run checks one unit");
            }
            targets.add(ProbeTarget.of(p));
        }
        for (String text : ranges) {
            Snapshots.Range r = Snapshots.range(context, text);
            if (!r.table().writable()) {
                throw new CliException(ExitCode.USAGE, "--range: only coils and holding registers can be written, not "
                        + Text.escape(text));
            }
            ProbeTarget t = ProbeTarget.of(r);
            for (Point p : Points.map(context)) {
                if (p.length() > 1 && p.unit().map(unit::equals).orElse(true) && t.overlaps(ProbeTarget.of(p))) {
                    throw new CliException(ExitCode.USAGE, "--range " + t.where() + " holds registers of "
                            + ProbeTarget.of(p).describe() + ", a value of several registers. Use --point '"
                            + Text.escape(p.name()) + "', or leave it out of the range");
                }
            }
            targets.add(t);
        }
        if (targets.size() > MAX_TARGETS) {
            throw new CliException(ExitCode.USAGE, "at most " + MAX_TARGETS + " targets in one run");
        }
        for (int i = 0; i < targets.size(); i++) {
            ProbeTarget t = targets.get(i);
            int most = t.table.bits() ? t.table.maxWrite() : ProbeTarget.MAX_REGISTERS;
            if (t.count > most) {
                throw new CliException(ExitCode.USAGE, t.describe() + ": at most " + most + " items in one target");
            }
            for (ProbeTarget other : targets.subList(0, i)) {
                if (t.overlaps(other)) {
                    throw new CliException(ExitCode.USAGE, t.describe() + " and " + other.describe() + " overlap");
                }
            }
        }
        return targets;
    }

    /** Reads the targets several times and keeps those that do not change by themselves. */
    private List<ProbeTarget> steady(ProbeReport report, UnitId unit, List<ProbeTarget> named) {
        Map<ProbeTarget, int[]> values = new LinkedHashMap<>();
        Map<ProbeTarget, String> out = new LinkedHashMap<>();
        Set<ProbeTarget> missed = new HashSet<>();
        Loops loop = new Loops(context);
        for (int look = 0; look < LOOKS; look++) {
            if (look > 0 && !loop.pause(LOOK_PAUSE)) {
                throw new CliException(ExitCode.REFUSED, "stopped. Nothing was sent.");
            }
            for (ProbeTarget t : named) {
                if (out.containsKey(t)) {
                    continue;
                }
                Answer<int[]> a = report.ask(c -> Reads.items(c, unit, t.table, t.address, t.count));
                Optional<String> failure = ProbeWriter.failure(a);
                if (failure.isPresent() && a.failure() instanceof ModbusTimeoutException && missed.add(t)) {
                    // A line can lose one answer.
                    continue;
                }
                if (failure.isPresent()) {
                    out.put(t, failure.get());
                } else if (values.putIfAbsent(t, a.value()) != null && !Arrays.equals(values.get(t), a.value())) {
                    out.put(t, "its value changes by itself: something else controls it");
                }
            }
        }
        List<ProbeTarget> kept = new ArrayList<>();
        for (ProbeTarget t : named) {
            Optional<String> why = Optional.ofNullable(out.get(t)).or(() -> t.hold(values.get(t)));
            if (why.isPresent()) {
                report.skipped(t.where(), why.get());
                context.diagnostic("warning: " + t.describe() + " is left out: " + why.get());
            } else {
                kept.add(t);
            }
        }
        if (kept.isEmpty()) {
            throw new CliException(ExitCode.REFUSED, "no target can be checked. Nothing was sent.");
        }
        return kept;
    }

    private void show(List<ProbeTarget> targets) {
        for (ProbeTarget t : targets) {
            List<Integer> before = Arrays.stream(t.before()).boxed().toList();
            context.note(t.describe() + ": " + before + " becomes " + Arrays.toString(t.test()) + ", then " + before
                    + " again, with functions " + String.join(", ", t.steps().stream()
                            .map(s -> Integer.toString(s.function())).distinct().toList()));
        }
        context.note("The values change several times. Do this on a test bench only.");
    }

    private int dryRun(OutputFormat format, SafetyGate gate, List<Change> plan) {
        if (format == OutputFormat.JSON) {
            Map<String, Object> doc = new LinkedHashMap<>();
            doc.put("schema", PLAN_SCHEMA);
            doc.put("dryRun", true);
            doc.put("changes", plan.stream().map(Changes::json).toList());
            json(doc);
        } else {
            plan.forEach(c -> context.println("would " + gate.describe(c)));
        }
        return ExitCode.SUCCESS.code();
    }

    /** Without a target: the points of the map that can be written. It sends nothing. */
    private int candidates(OutputFormat format) {
        List<Point> points = Points.map(context).stream().filter(p -> p.table().writable() && p.bit().isEmpty()
                && (p.table().bits() || p.type() != ValueType.BOOL)).toList();
        String command = "modbus <target> probe-write " + (points.isEmpty() ? "--range hr:10-11"
                : "--point '" + Text.escape(points.get(0).name()) + "'") + " --dry-run";
        if (format == OutputFormat.JSON) {
            Map<String, Object> doc = new LinkedHashMap<>();
            doc.put("schema", PLAN_SCHEMA);
            doc.put("points", points.stream().map(p -> Map.<String, Object>of("name", p.name(), "address",
                    References.of(p), "type", p.type().label())).toList());
            doc.put("next", command);
            json(doc);
        } else {
            if (!points.isEmpty()) {
                Table t = new Table("POINT", "ADDRESS", "TYPE");
                points.forEach(p -> t.row(p.name(), References.of(p), p.type().label()));
                context.print(t.render());
            }
            context.println(points.isEmpty() ? "No point map: name the coils or holding registers with --range."
                    : "The device does not say which of them it lets you write.");
            context.println("Nothing was sent. Choose values that move no equipment, then run:");
            context.println("  " + command);
        }
        return ExitCode.SUCCESS.code();
    }
}
