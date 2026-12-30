package com.monindo.protocol.modbus.cli.serve;

import com.monindo.protocol.modbus.CoilValues;
import com.monindo.protocol.modbus.DataBytes;
import com.monindo.protocol.modbus.ExceptionCode;
import com.monindo.protocol.modbus.RegisterValues;
import com.monindo.protocol.modbus.cli.config.Limits;
import com.monindo.protocol.modbus.cli.json.Json;
import com.monindo.protocol.modbus.cli.json.JsonException;
import com.monindo.protocol.modbus.cli.json.JsonReader;
import com.monindo.protocol.modbus.cli.output.Text;
import com.monindo.protocol.modbus.cli.point.Codec;
import com.monindo.protocol.modbus.points.Table;
import com.monindo.protocol.modbus.server.ModbusDataException;
import com.monindo.protocol.modbus.server.ModbusDataModel;
import com.monindo.protocol.modbus.server.RequestContext;
import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.SortedMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.Consumer;

/**
 * The data model of {@code serve}: it samples the sources, answers the reads from the last values, and runs the
 * {@code on-write} program before it answers a write. A reload replaces the configuration as a whole.
 */
public final class Publisher implements ModbusDataModel, AutoCloseable {

    /** The largest exponent of a number that a source gives, positive or negative. */
    private static final int MAX_EXPONENT = 400;

    private final Path directory;
    private final Clock clock;
    private final Consumer<String> log;
    private final HttpFetch http = new HttpFetch();
    private final ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "modbus-serve-timer");
        t.setDaemon(true);
        return t;
    });
    private final ExecutorService work = Executors.newThreadPerTaskExecutor(
            Thread.ofVirtual().name("modbus-serve-source-", 0).factory());
    private final LongAdder reads = new LongAdder();
    private final LongAdder writes = new LongAdder();
    private final LongAdder samples = new LongAdder();
    private final LongAdder failures = new LongAdder();
    private final LongAdder writeFailures = new LongAdder();
    private final LongAdder skipped = new LongAdder();
    private final LongAdder stdinRefused = new LongAdder();
    private final LongAdder reloads = new LongAdder();
    private final AtomicBoolean closed = new AtomicBoolean();
    private volatile Generation current;

    /** One point that runs. */
    private static final class Job {
        final ServeConfig.Entry entry;
        final AtomicBoolean running = new AtomicBoolean();
        final Semaphore writing = new Semaphore(1);
        ScheduledFuture<?> future;
        boolean failed;
        long lastValue;

        Job(ServeConfig.Entry entry) {
            this.entry = entry;
        }
    }

    /** A configuration and its values. */
    private final class Generation {
        final ServeConfig config;
        final DeviceImage image = new DeviceImage();
        final List<Job> jobs = new ArrayList<>();
        final Semaphore slots;
        final long start = clock.millis();
        volatile boolean stopped;

        Generation(ServeConfig config) {
            this.config = config;
            this.slots = new Semaphore(config.concurrency());
        }
    }

    public Publisher(ServeConfig config, Path directory, Clock clock, Consumer<String> log) {
        this.directory = directory;
        this.clock = clock;
        this.log = log;
        this.current = prepare(config, null);
    }

    /** Starts to sample the sources. */
    public void start() {
        schedule(current);
    }

    /**
     * Replaces the configuration. A point that did not change keeps its value.
     *
     * @param config the new configuration, with the same units
     * @return {@code false}, with no change, when the units are not the same: the server cannot change them
     */
    public synchronized boolean reload(ServeConfig config) {
        if (closed.get() || !config.units().equals(current.config.units())) {
            return false;
        }
        Generation old = current;
        Generation next = prepare(config, old);
        old.stopped = true;
        old.jobs.forEach(j -> {
            if (j.future != null) {
                j.future.cancel(false);
            }
        });
        current = next;
        reloads.increment();
        schedule(next);
        return true;
    }

    private Generation prepare(ServeConfig config, Generation old) {
        Generation g = new Generation(config);
        config.identification().forEach((unit, objects) -> objects.forEach((id, v) ->
                g.image.identification(unit, id, v)));
        for (ServeConfig.Entry e : config.points()) {
            int unit = e.unit();
            Table table = e.point().table();
            int address = e.point().address();
            int length = e.point().length();
            g.image.add(unit, e.point(), e.writable());
            e.status().ifPresent(s -> g.image.add(unit, statusPoint(s.table(), s.address()), false));
            Job job = new Job(e);
            job.lastValue = clock.millis();
            g.jobs.add(job);
            Optional<int[]> kept = old == null || old.jobs.stream().noneMatch(j -> j.entry.equals(e))
                    ? Optional.empty() : old.image.items(unit, table, address, length);
            ServeConfig.Source source = e.source().orElse(null);
            if (kept.isPresent()) {
                g.image.put(unit, table, address, kept.get());
                status(g, e, false);
            } else if (source instanceof ServeConfig.Constant c) {
                g.image.put(unit, table, address, e.items(c.value()));
                status(g, e, false);
            } else if (source == null) {
                g.image.put(unit, table, address, new int[length]);
                status(g, e, false);
            } else if (source instanceof ServeConfig.Generated gen) {
                g.image.put(unit, table, address, e.items(gen.generator().value(Duration.ZERO)));
                status(g, e, false);
            } else {
                // No value yet: a read fails, so a master never takes a zero for a measure.
                g.image.fail(unit, table, address, length);
                status(g, e, true);
            }
        }
        g.image.beforeRead(unit -> generate(g, unit));
        g.image.onWrite((unit, table, address, items) -> written(g, unit, table, address, items));
        return g;
    }

    private static com.monindo.protocol.modbus.points.Point statusPoint(Table table, int address) {
        return com.monindo.protocol.modbus.cli.point.PointCsv.point(Map.of("name", "status", "address",
                table.label() + ":" + address));
    }

    private void status(Generation g, ServeConfig.Entry e, boolean failed) {
        e.status().ifPresent(s -> g.image.put(e.unit(), s.table(), s.address(), new int[] {failed ? 1 : 0}));
    }

    private void generate(Generation g, int unit) {
        Duration elapsed = Duration.ofMillis(clock.millis() - g.start);
        for (ServeConfig.Entry e : g.config.points()) {
            if (e.unit() == unit && e.source().orElse(null) instanceof ServeConfig.Generated gen) {
                g.image.put(unit, e.point().table(), e.point().address(), e.items(gen.generator().value(elapsed)));
            }
        }
    }

    private void schedule(Generation g) {
        for (Job job : g.jobs) {
            ServeConfig.Source source = job.entry.source().orElse(null);
            Duration every = switch (source) {
                case ServeConfig.Exec x -> x.every();
                case ServeConfig.FileRead f -> f.every();
                case ServeConfig.Http h -> h.every();
                case ServeConfig.Stdin s when s.staleAfter().isPresent() -> Duration.ofMillis(500);
                case null, default -> null;
            };
            if (every != null) {
                long ms = every.toMillis();
                job.future = timer.scheduleAtFixedRate(() -> trigger(g, job), 0, ms, TimeUnit.MILLISECONDS);
            }
        }
    }

    private void trigger(Generation g, Job job) {
        if (g.stopped) {
            return;
        }
        if (job.entry.source().orElseThrow() instanceof ServeConfig.Stdin s) {
            synchronized (job) {
                if (!job.failed && clock.millis() - job.lastValue > s.staleAfter().orElseThrow().toMillis()) {
                    fail(g, job, "no value on standard input in time");
                }
            }
            return;
        }
        if (!job.running.compareAndSet(false, true)) {
            skipped.increment();
            return;
        }
        try {
            work.execute(() -> {
                try {
                    g.slots.acquire();
                    try {
                        sample(g, job);
                    } finally {
                        g.slots.release();
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } finally {
                    job.running.set(false);
                }
            });
        } catch (RejectedExecutionException e) {
            job.running.set(false);
        }
    }

    private void sample(Generation g, Job job) {
        if (g.stopped) {
            return;
        }
        samples.increment();
        Scripts.Result r = read(job.entry);
        synchronized (job) {
            if (g.stopped) {
                return;
            }
            if (!r.ok()) {
                fail(g, job, r.why());
                return;
            }
            try {
                value(g, job, text(job.entry, r.output()));
            } catch (IllegalArgumentException e) {
                fail(g, job, Text.oneLine(e.getMessage()));
            }
        }
    }

    /** One read of a source that is a program, a file or an address. */
    private Scripts.Result read(ServeConfig.Entry e) {
        return switch (e.source().orElseThrow()) {
            case ServeConfig.Exec x -> Scripts.run(x.command(), environment(x.env(), e), directory, "", x.timeout());
            case ServeConfig.FileRead f -> {
                try {
                    yield new Scripts.Result(true, com.monindo.protocol.modbus.cli.config.SecureFiles.read(f.path(),
                            Limits.SERVE_OUTPUT), "");
                } catch (IOException x) {
                    yield Scripts.Result.failed("the file cannot be read: "
                            + com.monindo.protocol.modbus.cli.config.SecureFiles.reason(x));
                }
            }
            case ServeConfig.Http h -> http.get(h.url(), h.timeout());
            default -> throw new IllegalStateException("not a source that is read");
        };
    }

    /** The value in the answer of a source: the text, or the JSON member that the pointer selects. */
    private static String text(ServeConfig.Entry e, String output) {
        Optional<String> pointer = switch (e.source().orElseThrow()) {
            case ServeConfig.Exec x -> x.pointer();
            case ServeConfig.FileRead f -> f.pointer();
            case ServeConfig.Http h -> h.pointer();
            default -> Optional.empty();
        };
        String stripped = output.strip();
        if (pointer.isEmpty()) {
            if (stripped.isEmpty()) {
                throw new IllegalArgumentException("the source gave no value");
            }
            int end = stripped.indexOf('\n');
            return end < 0 ? stripped : stripped.substring(0, end).strip();
        }
        Object document;
        try {
            document = JsonReader.read(stripped);
        } catch (JsonException x) {
            throw new IllegalArgumentException("the source did not give JSON", x);
        }
        return JsonPointer.get(document, pointer.get()).map(Publisher::scalar).orElseThrow(() ->
                new IllegalArgumentException("the JSON has no value at " + Text.escape(pointer.get())));
    }

    private static String scalar(Object v) {
        if (v instanceof String s) {
            return s;
        }
        if (v instanceof BigDecimal d) {
            // The digits of a number such as 1e999999999 do not fit in the memory.
            if (Math.abs((long) d.scale()) > MAX_EXPONENT) {
                throw new IllegalArgumentException("the exponent of the number is out of range");
            }
            return d.toPlainString();
        }
        if (v instanceof Number || v instanceof Boolean) {
            return v.toString();
        }
        throw new IllegalArgumentException("the value is not a number, a text or a boolean");
    }

    /** Takes a new value. The caller holds the monitor of the job. */
    private void value(Generation g, Job job, String text) {
        ServeConfig.Entry e = job.entry;
        int[] items = e.items(text);
        Optional<String> outside = e.outside(items);
        if (outside.isPresent()) {
            fail(g, job, outside.get());
            return;
        }
        g.image.put(e.unit(), e.point().table(), e.point().address(), items);
        status(g, e, false);
        job.lastValue = clock.millis();
        if (job.failed) {
            job.failed = false;
            log.accept("source: " + e.label() + ": has a value again");
        }
    }

    /** The caller holds the monitor of the job. */
    private void fail(Generation g, Job job, String why) {
        ServeConfig.Entry e = job.entry;
        if (e.onFailure() == ServeConfig.OnFailure.EXCEPTION) {
            g.image.fail(e.unit(), e.point().table(), e.point().address(), e.point().length());
        }
        status(g, e, true);
        failures.increment();
        if (!job.failed) {
            job.failed = true;
            log.accept("source: " + e.label() + ": " + Text.oneLine(why));
        }
    }

    private static Map<String, String> environment(Map<String, String> own, ServeConfig.Entry e) {
        Map<String, String> env = new LinkedHashMap<>(own);
        env.put("MODBUS_UNIT", Integer.toString(e.unit()));
        env.put("MODBUS_POINT", e.point().name());
        env.put("MODBUS_TABLE", e.point().table().label());
        env.put("MODBUS_ADDRESS", Integer.toString(e.point().address()));
        return env;
    }

    /** Runs the on-write program of each point of a write, before the server answers. */
    private void written(Generation g, int unit, Table table, int address, int[] items) {
        List<Job> hit = new ArrayList<>();
        Map<Job, int[]> values = new LinkedHashMap<>();
        for (Job job : g.jobs) {
            ServeConfig.Entry e = job.entry;
            int first = e.point().address();
            int length = e.point().length();
            if (e.unit() != unit || e.point().table() != table || first + length <= address
                    || first >= address + items.length) {
                continue;
            }
            boolean whole = first >= address && first + length <= address + items.length;
            if (!whole) {
                if (e.onWrite().isPresent() || e.min().isPresent() || e.max().isPresent()) {
                    // A part of a value cannot be checked or given to a program.
                    throw new ModbusDataException(ExceptionCode.ILLEGAL_DATA_VALUE);
                }
                continue;
            }
            int[] value = new int[length];
            System.arraycopy(items, first - address, value, 0, length);
            Optional<String> outside = e.outside(value);
            if (outside.isPresent()) {
                log.accept("write: " + e.label() + " refused: " + outside.get());
                throw new ModbusDataException(ExceptionCode.ILLEGAL_DATA_VALUE);
            }
            hit.add(job);
            values.put(job, value);
        }
        writes.increment();
        for (Job job : hit) {
            job.entry.onWrite().ifPresent(on -> run(g, job, on, values.get(job)));
        }
    }

    private void run(Generation g, Job job, ServeConfig.OnWrite on, int[] items) {
        ServeConfig.Entry e = job.entry;
        Object value = e.point().table().bits() ? Boolean.valueOf(items[0] != 0)
                : Codec.decode(e.point(), RegisterValues.of(items));
        String text = value instanceof BigDecimal d ? d.toPlainString() : value.toString();
        Map<String, String> env = environment(on.env(), e);
        env.put("MODBUS_VALUE", text.replace("\0", ""));
        Map<String, Object> input = new LinkedHashMap<>();
        input.put("unit", e.unit());
        input.put("point", e.point().name());
        input.put("table", e.point().table().label());
        input.put("address", e.point().address());
        input.put("value", value);
        input.put("items", java.util.Arrays.stream(items).boxed().toList());
        Scripts.Result r;
        // One write of a point at a time.
        job.writing.acquireUninterruptibly();
        try {
            r = Scripts.run(on.command(), env, directory, Json.write(input, false) + "\n", on.timeout());
        } finally {
            job.writing.release();
        }
        if (!r.ok()) {
            writeFailures.increment();
            log.accept("write: " + e.label() + " failed: " + Text.oneLine(r.why()));
            throw new ModbusDataException(ExceptionCode.SERVER_DEVICE_FAILURE);
        }
    }

    /**
     * Runs each source once, for {@code serve --check}. No {@code on-write} program runs.
     *
     * @return the points with a source that is read, each with its value or its failure
     */
    public List<Map<String, Object>> check() {
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Job job : current.jobs) {
            ServeConfig.Entry e = job.entry;
            ServeConfig.Source source = e.source().orElse(null);
            if (!(source instanceof ServeConfig.Exec || source instanceof ServeConfig.FileRead
                    || source instanceof ServeConfig.Http)) {
                continue;
            }
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("unit", e.unit());
            row.put("point", e.point().name());
            Scripts.Result r = read(e);
            String value = null;
            String error = r.ok() ? null : r.why();
            if (r.ok()) {
                try {
                    value = text(e, r.output());
                    error = e.outside(e.items(value)).orElse(null);
                } catch (IllegalArgumentException x) {
                    error = Text.oneLine(x.getMessage());
                }
            }
            row.put("value", value);
            row.put("error", error);
            rows.add(row);
        }
        return rows;
    }

    /** Whether a point takes its value from standard input. */
    public boolean readsStandardInput() {
        return current.config.points().stream().anyMatch(e -> e.source().orElse(null) instanceof ServeConfig.Stdin);
    }

    /**
     * Reads JSON lines, one value or one failure each, until the end of the input or {@link #close}.
     *
     * @param raw the standard input
     */
    public void readStandardInput(InputStream raw) {
        Thread.ofVirtual().name("modbus-serve-stdin").start(() -> {
            try (InputStream in = new BufferedInputStream(raw)) {
                long number = 0;
                while (!closed.get()) {
                    ByteArrayOutputStream line = new ByteArrayOutputStream();
                    int c;
                    while ((c = in.read()) >= 0 && c != '\n') {
                        if (line.size() <= Limits.MAX_SERVE_LINE) {
                            line.write(c);
                        }
                    }
                    if (c < 0 && line.size() == 0) {
                        break;
                    }
                    number++;
                    if (line.size() > Limits.MAX_SERVE_LINE) {
                        refuse(number, "the line is too long");
                    } else if (!line.toString(StandardCharsets.UTF_8).isBlank()) {
                        line(number, line.toString(StandardCharsets.UTF_8));
                    }
                }
                if (!closed.get()) {
                    log.accept("stdin: end of input; the values stay");
                }
            } catch (IOException e) {
                if (!closed.get()) {
                    log.accept("stdin: cannot be read: " + Text.oneLine(e.getMessage()));
                }
            }
        });
    }

    private void line(long number, String text) {
        Map<String, Object> m;
        try {
            m = JsonReader.readObject(text.strip());
        } catch (JsonException e) {
            refuse(number, "not a JSON object");
            return;
        }
        if (!List.of("unit", "point", "value", "error").containsAll(m.keySet())
                || m.containsKey("value") == m.containsKey("error")) {
            refuse(number, "give point, then value or error, and unit when two units have the name");
            return;
        }
        Generation g = current;
        List<Job> found = g.jobs.stream()
                .filter(j -> j.entry.source().orElse(null) instanceof ServeConfig.Stdin)
                .filter(j -> j.entry.point().name().equals(m.get("point")))
                .filter(j -> !m.containsKey("unit")
                        || String.valueOf(m.get("unit")).equals(Integer.toString(j.entry.unit())))
                .toList();
        if (found.size() != 1) {
            refuse(number, found.isEmpty() ? "no point of that name has a stdin source"
                    : "two units have that name: give unit");
            return;
        }
        Job job = found.get(0);
        synchronized (job) {
            samples.increment();
            if (m.containsKey("error")) {
                fail(g, job, String.valueOf(m.get("error")));
                return;
            }
            try {
                value(g, job, scalar(m.get("value")));
            } catch (IllegalArgumentException e) {
                fail(g, job, Text.oneLine(e.getMessage()));
            }
        }
    }

    private void refuse(long number, String why) {
        stdinRefused.increment();
        log.accept("stdin: line " + number + " is refused: " + why);
    }

    /** The counters, in the Prometheus text format. */
    public String metrics() {
        Generation g = current;
        long inFault = g.jobs.stream().filter(j -> {
            synchronized (j) {
                return j.failed;
            }
        }).count();
        StringBuilder b = new StringBuilder();
        metric(b, "points", "gauge", "Points of the configuration.", g.jobs.size());
        metric(b, "points_in_fault", "gauge", "Points whose source has failed.", inFault);
        metric(b, "read_requests_total", "counter", "Read requests answered from the values.", reads.sum());
        metric(b, "write_requests_total", "counter", "Write requests that passed the checks.", writes.sum());
        metric(b, "write_failures_total", "counter", "Writes that an on-write program failed.", writeFailures.sum());
        metric(b, "samples_total", "counter", "Reads of the sources.", samples.sum());
        metric(b, "sample_failures_total", "counter", "Failures of the sources.", failures.sum());
        metric(b, "samples_skipped_total", "counter", "Reads not started: the one before still ran.", skipped.sum());
        metric(b, "stdin_refused_total", "counter", "Lines of standard input that were refused.", stdinRefused.sum());
        metric(b, "reloads_total", "counter", "Reloads of the configuration.", reloads.sum());
        return b.toString();
    }

    private static void metric(StringBuilder b, String name, String type, String help, long value) {
        b.append("# HELP modbus_serve_").append(name).append(' ').append(help).append('\n')
                .append("# TYPE modbus_serve_").append(name).append(' ').append(type).append('\n')
                .append("modbus_serve_").append(name).append(' ').append(value).append('\n');
    }

    @Override
    public CoilValues readCoils(RequestContext context, int address, int quantity) {
        reads.increment();
        return current.image.readCoils(context, address, quantity);
    }

    @Override
    public CoilValues readDiscreteInputs(RequestContext context, int address, int quantity) {
        reads.increment();
        return current.image.readDiscreteInputs(context, address, quantity);
    }

    @Override
    public RegisterValues readHoldingRegisters(RequestContext context, int address, int quantity) {
        reads.increment();
        return current.image.readHoldingRegisters(context, address, quantity);
    }

    @Override
    public RegisterValues readInputRegisters(RequestContext context, int address, int quantity) {
        reads.increment();
        return current.image.readInputRegisters(context, address, quantity);
    }

    @Override
    public void writeCoils(RequestContext context, int address, CoilValues values) {
        current.image.writeCoils(context, address, values);
    }

    @Override
    public void writeRegisters(RequestContext context, int address, RegisterValues values) {
        current.image.writeRegisters(context, address, values);
    }

    @Override
    public SortedMap<Integer, DataBytes> deviceIdentification(RequestContext context) {
        return current.image.deviceIdentification(context);
    }

    @Override
    public void close() {
        if (closed.compareAndSet(false, true)) {
            current.stopped = true;
            timer.shutdownNow();
            work.shutdownNow();
            http.close();
        }
    }
}
