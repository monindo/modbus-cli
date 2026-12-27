package com.monindo.protocol.modbus.cli.command;

import com.monindo.protocol.modbus.DataBytes;
import com.monindo.protocol.modbus.DeviceIdentification;
import com.monindo.protocol.modbus.FileReference;
import com.monindo.protocol.modbus.UnitId;
import com.monindo.protocol.modbus.cli.CliException;
import com.monindo.protocol.modbus.cli.Context;
import com.monindo.protocol.modbus.cli.ExitCode;
import com.monindo.protocol.modbus.cli.Session;
import com.monindo.protocol.modbus.cli.command.ProbeReport.Answer;
import com.monindo.protocol.modbus.cli.command.ProbeReport.Verdict;
import com.monindo.protocol.modbus.cli.output.OutputFormat;
import com.monindo.protocol.modbus.cli.output.Text;
import com.monindo.protocol.modbus.cli.point.References;
import com.monindo.protocol.modbus.client.poll.ReadRequest;
import com.monindo.protocol.modbus.points.Point;
import com.monindo.protocol.modbus.points.Table;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.Set;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;

/**
 * {@code probe}: the checks of one unit that change nothing, as a report that the user can send to the maintainers. It
 * reads only what the user named, address 0 and address 65535: it never scans.
 */
@Command(name = "probe", description = "Check how the command works with one unit, on a test bench, and write a report "
        + "to a file: each read function, the points of the map, the diagnostic functions and the identification. It "
        + "changes no value and no configuration. The report holds the address, the names and the values of the device. "
        + "The command sends it to nobody.")
public final class ProbeCommand extends BaseCommand {

    static final String SCHEMA = "modbus-probe/2";
    /** The most points and ranges of one run. */
    static final int MAX_POINTS = 200;
    /** The most items of the points and ranges of one run. */
    static final int MAX_ITEMS = 2000;
    private static final int MAX_HALVES = 8;
    private static final int MAX_STREAM = 16;

    private static final String VALID = "an answer, or exception 1";

    @Option(names = "--range", paramLabel = "TABLE:FIRST-LAST", description = "Also read these addresses, such as "
            + "hr:0-99. Can be repeated. Some devices clear a counter when it is read.")
    private List<String> ranges = new ArrayList<>();

    @Option(names = "--file-record", paramLabel = "FILE:RECORD:LENGTH", description = "Check the read of a file record "
            + "(function 20) there, such as 4:0:2.")
    private String fileRecord;

    @Option(names = "--fifo", paramLabel = "ADDRESS", description = "Check the read of a queue (function 24) at this "
            + "address.")
    private Integer fifo;

    @Option(names = "--file", paramLabel = "FILE", description = "The report file. Default: probe-<date>-<id>.json in "
            + "the working directory.")
    private String file;

    private ProbeReport report;
    private UnitId unit;
    private final Map<String, String> identification = new LinkedHashMap<>();

    public ProbeCommand(Context context) {
        super(context, "probe");
    }

    @Override
    public String schema() {
        return SCHEMA;
    }

    @Override
    public Integer call() {
        OutputFormat format = format();
        unit = context.session().unit(OptionalInt.empty());
        if (unit.value() == 0 && context.session().target().serialFrames()) {
            throw new CliException(ExitCode.USAGE, "unit 0 on a serial line is a broadcast: no device answers it");
        }
        List<Snapshots.Range> wanted = ranges.stream().map(r -> Snapshots.range(context, r)).toList();
        if (wanted.size() > MAX_POINTS || wanted.stream().mapToInt(Snapshots.Range::count).sum() > MAX_ITEMS) {
            throw new CliException(ExitCode.USAGE, "--range: at most " + MAX_ITEMS + " items in all");
        }
        FileReference record = fileRecord == null ? null : fileReference(fileRecord);
        if (fifo != null && (fifo < 0 || fifo > 0xFFFF)) {
            throw new CliException(ExitCode.USAGE, "--fifo: an address is 0 to 65535");
        }
        report = new ProbeReport(context, "probe", SCHEMA, file);
        try (AnomalyCapture capture = new AnomalyCapture(context.options().anomalyReports())) {
            // A device that cannot be reached gives exit code 3 and no report.
            context.session().client();
            List<Point> points = points();
            Map<Table, Integer> maximum = new LinkedHashMap<>();
            for (Table t : Table.values()) {
                maximum.put(t, table(t, first(t, wanted, points)));
            }
            Map<String, Object> more = new LinkedHashMap<>();
            more.put("identification", identification);
            more.put("points", readPoints(points));
            more.put("ranges", readRanges(wanted, maximum));
            line();
            named(record);
            boolean known = identify();
            if (points.isEmpty() && wanted.isEmpty()) {
                context.note("note: the coverage is small: give --range, or a site profile with a point map, to check "
                        + "your own registers");
            }
            report.finish(capture, unit.value(), more, format == OutputFormat.JSON, known ? ""
                    : "The device does not identify itself: write its vendor, model and firmware in the message.",
                    "The report was not sent.");
        }
        if (report.silent()) {
            return ExitCode.NO_ANSWER.code();
        }
        return report.any(ProbeReport.FAIL, ProbeReport.NO_ANSWER) ? ExitCode.PARTIAL.code()
                : ExitCode.SUCCESS.code();
    }

    private static FileReference fileReference(String text) {
        String[] parts = text.split(":", -1);
        try {
            if (parts.length == 3) {
                return new FileReference(Integer.parseInt(parts[0]), Integer.parseInt(parts[1]),
                        Integer.parseInt(parts[2]));
            }
        } catch (IllegalArgumentException e) {
            // reported below
        }
        throw new CliException(ExitCode.USAGE, "--file-record: file:record:length such as 4:0:2, but was '"
                + Text.escape(text) + "'");
    }

    /** The points of the map that belong to the unit, up to the limits. */
    private List<Point> points() {
        List<Point> all = Points.map(context);
        List<Point> mine = all.stream().filter(p -> p.unit().map(unit::equals).orElse(true)).toList();
        List<Point> kept = new ArrayList<>();
        int items = 0;
        for (Point p : mine) {
            items += p.length();
            if (kept.size() == MAX_POINTS || items > MAX_ITEMS) {
                break;
            }
            kept.add(p);
        }
        if (mine.size() < all.size()) {
            report.skipped("points", (all.size() - mine.size()) + " points of the map are in other units: run probe "
                    + "for each unit with --unit");
        }
        if (kept.size() < mine.size()) {
            report.skipped("points", (mine.size() - kept.size()) + " more points of the map: one run reads at most "
                    + MAX_POINTS + " points and " + MAX_ITEMS + " items");
        }
        return kept;
    }

    /** The first address that the user knows in a table, else 0. */
    private static int first(Table t, List<Snapshots.Range> ranges, List<Point> points) {
        return ranges.stream().filter(r -> r.table() == t).map(Snapshots.Range::address).findFirst()
                .or(() -> points.stream().filter(p -> p.table() == t).map(Point::address).findFirst()).orElse(0);
    }

    // ---- the four tables

    /** Checks a table, and gives the most items that one request can read. */
    private int table(Table t, int address) {
        int function = function(t);
        String name = "read-" + t.label();
        String where = t.label() + ":" + address;
        Answer<int[]> one = items(t, address, 1);
        report.check(name + "-one", function, where, "one item, or exception 1 or 2",
                one.ok() ? new Verdict(ProbeReport.PASS, "1 item", "") : address(one, "no item at this address"),
                one.ok() ? list(one.value()) : null);

        int most = Math.min(t.maxRead(), 0x10000 - address);
        int limit = most;
        if (one.ok()) {
            Answer<int[]> maximum = items(t, address, most);
            Verdict v = maximum.ok() ? new Verdict(ProbeReport.PASS, most + " items", "")
                    : address(maximum, "the table is shorter");
            if (maximum.code() == 3) {
                limit = smaller(t, address, most);
                v = limit == 0 ? v : v.as(ProbeReport.VARIANT, "one request reads fewer than " + most + " items; "
                        + limit + " work");
                limit = limit == 0 ? most : limit;
            }
            report.check(name + "-maximum", function, where, most + " items, or exception 2 when the table is shorter",
                    v, null);
        } else {
            report.skipped(name + "-maximum", "one item cannot be read at " + where);
        }

        Answer<int[]> last = items(t, 0xFFFF, 1);
        Verdict v = last.ok() ? new Verdict(ProbeReport.PASS, "1 item", "the device has this address")
                : address(last, "");
        if (last.code() == 3 || last.code() == 4) {
            v = v.as(ProbeReport.VARIANT, "another exception than 2 for an address that does not exist");
        }
        report.check(name + "-last-address", function, t.label() + ":65535", "exception 2, or one item", v, null);
        return limit;
    }

    private Answer<int[]> items(Table t, int address, int count) {
        return report.ask(c -> Reads.items(c, unit, t, address, count));
    }

    /** After exception 3 to a long read: half the number of items until it works; 0 if none does. */
    private int smaller(Table t, int address, int most) {
        int count = most / 2;
        for (int i = 0; i < MAX_HALVES && count > 0; i++) {
            Answer<int[]> a = items(t, address, count);
            if (a.ok()) {
                return count;
            }
            if (a.code() == 0) {
                return 0;
            }
            count /= 2;
        }
        return 0;
    }

    /** The verdict of a read that failed: exception 2 is a correct answer to an address outside the table. */
    private static Verdict address(Answer<?> a, String meaning) {
        Verdict v = ProbeReport.failure(a.failure());
        return a.code() == 2 ? v.as(ProbeReport.PASS, meaning) : v;
    }

    private static List<Integer> list(int[] items) {
        return Arrays.stream(items).boxed().toList();
    }

    // ---- the points and the ranges of the user

    /** Reads each point alone, then all of them grouped, and compares. */
    private List<Object> readPoints(List<Point> points) {
        List<Object> out = new ArrayList<>();
        if (points.isEmpty()) {
            report.skipped("points", "no point map for this unit");
            return out;
        }
        List<Reads.Value> alone = new ArrayList<>();
        int failed = 0;
        String first = "";
        for (Point p : points) {
            Reads.Value v = alone(p);
            alone.add(v);
            out.add(json(p, v));
            if (v.failure().isPresent()) {
                failed++;
                first = first.isEmpty() ? References.of(p) + ": " + ProbeReport.failure(v.failure().get()).actual()
                        : first;
            }
        }
        report.check("points", 3, null, "a value for each point", failed == 0
                ? new Verdict(ProbeReport.PASS, points.size() + " points", "")
                : new Verdict(ProbeReport.FAIL, failed + " of " + points.size() + " points cannot be read",
                        "the first: " + first), null);

        Set<ReadRequest> sent = new HashSet<>();
        Answer<List<Reads.Value>> grouped = report.ask(c -> Reads.read(context, points, 0, sent));
        context.session().dropLostClient();
        report.more(sent.size() - 1);
        List<String> different = new ArrayList<>();
        int moving = 0;
        for (int i = 0; grouped.ok() && i < points.size(); i++) {
            Reads.Value a = alone.get(i);
            Reads.Value b = grouped.value().get(i);
            if (a.failure().isEmpty() && !a.raw().equals(b.raw())) {
                // A value that changes by itself is not a difference between two requests.
                if (b.failure().isEmpty() && !alone(points.get(i)).raw().equals(a.raw())) {
                    moving++;
                } else {
                    different.add(References.of(points.get(i)));
                }
            }
        }
        String moves = moving == 0 ? "" : moving + " values changed between the reads and were not compared";
        Verdict v = !grouped.ok() ? ProbeReport.failure(grouped.failure())
                : different.isEmpty() ? new Verdict(ProbeReport.PASS, "the same values", moves)
                : new Verdict(ProbeReport.FAIL, different.size() + " points differ", "the first: " + different.get(0));
        report.check("points-grouped", 3, null, "the same values as one by one", v, null);
        return out;
    }

    private Reads.Value alone(Point p) {
        Answer<List<Reads.Value>> a = report.ask(c -> Reads.read(context, List.of(p), 0));
        // The failure of a point is in its value: the connection can be lost also after a normal end.
        context.session().dropLostClient();
        return a.ok() ? a.value().get(0) : new Reads.Value(p, unit.value(), List.of(), null,
                java.util.Optional.of(a.failure()));
    }

    private static Map<String, Object> json(Point p, Reads.Value v) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("name", ProbeReport.text(p.name()));
        m.put("address", References.of(p));
        m.put("type", p.type().label());
        m.put("order", p.wordOrder().name().toLowerCase(java.util.Locale.ROOT));
        if (v.failure().isPresent()) {
            m.put("error", ProbeReport.failure(v.failure().get()).actual());
        } else {
            m.put("raw", v.raw());
            m.put("value", ProbeReport.text(Rows.text(v.value())));
        }
        return m;
    }

    /** Reads each range in requests as long as the device permits, then its last item alone. */
    private List<Object> readRanges(List<Snapshots.Range> wanted, Map<Table, Integer> maximum) {
        List<Object> out = new ArrayList<>();
        for (Snapshots.Range r : wanted) {
            String where = r.table().label() + ":" + r.address() + "-" + (r.address() + r.count() - 1);
            List<Integer> items = new ArrayList<>();
            Verdict v = null;
            int most = maximum.get(r.table());
            for (int start = 0; v == null && start < r.count(); start += most) {
                Answer<int[]> a = items(r.table(), r.address() + start, Math.min(most, r.count() - start));
                if (a.ok()) {
                    items.addAll(list(a.value()));
                } else {
                    v = ProbeReport.failure(a.failure());
                }
            }
            if (v == null) {
                v = last(r, items.get(items.size() - 1));
            }
            report.check("range", function(r.table()), where, "each item, the same alone and grouped", v, null);
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("table", r.table().label());
            m.put("address", r.address());
            m.put("items", items);
            out.add(m);
        }
        if (wanted.isEmpty()) {
            report.skipped("range", "no --range");
        }
        return out;
    }

    private Verdict last(Snapshots.Range r, int grouped) {
        int address = r.address() + r.count() - 1;
        Answer<int[]> alone = items(r.table(), address, 1);
        if (!alone.ok()) {
            return ProbeReport.failure(alone.failure());
        }
        String actual = r.count() + " items";
        if (alone.value()[0] == grouped) {
            return new Verdict(ProbeReport.PASS, actual, "");
        }
        Answer<int[]> again = items(r.table(), address, 1);
        return again.ok() && again.value()[0] == alone.value()[0]
                ? new Verdict(ProbeReport.FAIL, "another value alone", "the last item gives " + grouped + " grouped, "
                        + alone.value()[0] + " alone")
                : new Verdict(ProbeReport.PASS, actual, "the last item changes by itself and was not compared");
    }

    private static int function(Table t) {
        return switch (t) {
            case COIL -> 1;
            case DISCRETE_INPUT -> 2;
            case HOLDING_REGISTER -> 3;
            case INPUT_REGISTER -> 4;
        };
    }

    // ---- the functions of a serial line

    private void line() {
        Answer<Integer> status = report.ask(c -> Session.await(c.readExceptionStatus(unit)));
        simple("exception-status", 7, status, status.value());

        DataBytes sent = DataBytes.of((byte) 0xA5, (byte) 0x37);
        Answer<DataBytes> echo = report.ask(c -> Session.await(c.diagnostics(unit, 0, sent)));
        report.check("diagnostic-echo", 8, null, "the same data, or exception 1", !echo.ok()
                ? ProbeReport.failure(echo.failure()) : echo.value().equals(sent)
                ? new Verdict(ProbeReport.PASS, "the same data", "")
                : new Verdict(ProbeReport.FAIL, "other data: " + hex(echo.value()), ""), null);
        counters(echo.code() == 1);

        Answer<Map<String, Object>> counter = report.ask(c -> {
            var answer = Session.await(c.getCommEventCounter(unit));
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("status", answer.status());
            m.put("eventCount", answer.eventCount());
            return m;
        });
        simple("comm-event-counter", 11, counter, counter.value());
        Answer<Map<String, Object>> log = report.ask(c -> {
            var answer = Session.await(c.getCommEventLog(unit));
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("status", answer.status());
            m.put("eventCount", answer.eventCount());
            m.put("messageCount", answer.messageCount());
            m.put("events", hex(answer.events()));
            return m;
        });
        simple("comm-event-log", 12, log, log.value());
    }

    private void simple(String name, int function, Answer<?> a, Object value) {
        report.check(name, function, null, VALID, a.ok() ? new Verdict(ProbeReport.PASS, "an answer", "")
                : ProbeReport.failure(a.failure()), value);
    }

    /** The diagnostic register (sub-function 2) and the counters (11 to 18): a device can have some of them. */
    private void counters(boolean refused) {
        if (refused) {
            report.skipped("diagnostic-counters", "the device does not have function 8");
            return;
        }
        Map<String, Object> values = new LinkedHashMap<>();
        List<Integer> missing = new ArrayList<>();
        Verdict v = null;
        for (int sub : new int[] {2, 11, 12, 13, 14, 15, 16, 17, 18}) {
            Answer<DataBytes> a = report.ask(c -> Session.await(c.diagnostics(unit, sub,
                    DataBytes.of((byte) 0, (byte) 0))));
            if (a.ok() && a.value().length() == 2) {
                values.put("sub" + sub, a.value().get(0) << 8 | a.value().get(1));
            } else if (a.ok()) {
                v = new Verdict(ProbeReport.FAIL, "sub-function " + sub + " gives " + a.value().length() + " bytes", "");
            } else if (a.code() == 1 || a.code() == 3) {
                missing.add(sub);
            } else {
                v = ProbeReport.failure(a.failure()).because("at sub-function " + sub);
                break;
            }
        }
        if (v == null) {
            v = values.isEmpty() ? new Verdict(ProbeReport.NOT_APPLICABLE, "each one is refused", "")
                    : new Verdict(ProbeReport.PASS, values.size() + " values", missing.isEmpty() ? ""
                            : "the device does not have the sub-functions " + missing);
        }
        report.check("diagnostic-counters", 8, null, "two bytes for each one that the device has", v,
                values.isEmpty() ? null : values);
    }

    // ---- files and queues, where the user says

    private void named(FileReference record) {
        if (record == null) {
            report.skipped("file-record", "no --file-record");
        } else {
            Answer<List<Integer>> a = report.ask(c -> list(Session.await(c.readFileRecord(unit, List.of(record)))
                    .get(0).toArray()));
            report.check("file-record", 20, fileRecord, record.length() + " registers, or exception 1 or 2",
                    a.ok() ? new Verdict(ProbeReport.PASS, a.value().size() + " registers", "")
                            : address(a, "no record at this place"), a.value());
        }
        if (fifo == null) {
            report.skipped("fifo-queue", "no --fifo");
        } else {
            Answer<List<Integer>> a = report.ask(c -> list(Session.await(c.readFifoQueue(unit, fifo)).toArray()));
            report.check("fifo-queue", 24, fifo.toString(), "0 to 31 registers, or exception 1 or 2",
                    a.ok() ? new Verdict(ProbeReport.PASS, a.value().size() + " registers", "")
                            : address(a, "no queue at this address"), a.value());
        }
    }

    // ---- the identity

    /** Functions 17 and 43. Returns whether the device said anything about itself. */
    private boolean identify() {
        Answer<DataBytes> server = report.ask(c -> Session.await(c.reportServerId(unit)));
        simple("report-server-id", 17, server, server.ok() ? hex(server.value()) : null);
        boolean refused = false;
        for (int code = 1; code <= 3; code++) {
            if (refused) {
                report.skipped("device-identification-" + code, "the device does not have function 43");
            } else {
                refused = stream(code);
            }
        }
        if (refused) {
            report.skipped("device-identification-4", "the device does not have function 43");
        } else {
            Answer<DeviceIdentification> a = report.ask(c -> Session.await(c.readDeviceIdentification(unit, 4, 0)));
            Verdict v = a.ok() ? a.value().objects().size() == 1 && a.value().objects().get(0).id() == 0
                    ? new Verdict(ProbeReport.PASS, "object 0", "")
                    : new Verdict(ProbeReport.FAIL, a.value().objects().size() + " objects", "")
                    : ProbeReport.failure(a.failure());
            if (a.code() == 2 || a.code() == 3) {
                v = v.as(ProbeReport.NOT_APPLICABLE, "the device gives its objects in a list only");
            }
            report.check("device-identification-4", 43, null, "object 0 alone", v, null);
        }
        return server.ok() || !identification.isEmpty();
    }

    /** Reads the objects of one access code, over several requests. Returns whether the device lacks the function. */
    private boolean stream(int code) {
        int next = 0;
        int objects = 0;
        Verdict v = null;
        for (int i = 0; v == null && i < MAX_STREAM; i++) {
            int from = next;
            Answer<DeviceIdentification> a = report.ask(c -> Session.await(c.readDeviceIdentification(unit, code,
                    from)));
            if (!a.ok()) {
                v = ProbeReport.failure(a.failure());
                if (a.code() == 1) {
                    report.check("device-identification-" + code, 43, null, VALID, v, null);
                    return true;
                }
                continue;
            }
            for (DeviceIdentification.DeviceObject o : a.value().objects()) {
                objects++;
                identification.put(Identity.name(o.id()), ProbeReport.text(Identity.text(o.value())));
            }
            if (!a.value().moreFollows()) {
                v = new Verdict(ProbeReport.PASS, objects + " objects, conformity level "
                        + a.value().conformityLevel(), "");
            } else if (a.value().nextObjectId() <= next) {
                v = new Verdict(ProbeReport.FAIL, "the next object is " + a.value().nextObjectId() + " after " + next,
                        "the list does not advance");
            }
            next = a.value().nextObjectId();
        }
        report.check("device-identification-" + code, 43, null, "the objects, or those of a lower level", v != null ? v
                : new Verdict(ProbeReport.FAIL, "more than " + MAX_STREAM + " answers", "the list does not end"), null);
        return false;
    }

    private static String hex(DataBytes data) {
        return HexFormat.of().formatHex(data.toByteArray());
    }
}
