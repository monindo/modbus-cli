package com.monindo.protocol.modbus.cli.ui;

import com.monindo.protocol.modbus.cli.ExitCode;
import com.monindo.protocol.modbus.cli.Host;
import com.monindo.protocol.modbus.cli.Line;
import com.monindo.protocol.modbus.cli.Main;
import com.monindo.protocol.modbus.cli.json.Json;
import com.monindo.protocol.modbus.cli.json.JsonException;
import com.monindo.protocol.modbus.cli.json.JsonReader;
import com.monindo.protocol.modbus.cli.output.Csv;
import com.monindo.protocol.modbus.cli.output.Text;
import com.monindo.protocol.modbus.cli.safety.Change;
import com.monindo.protocol.modbus.cli.safety.Confirmer;
import com.monindo.protocol.modbus.cli.ui.Operations.Effect;
import com.monindo.protocol.modbus.cli.ui.Operations.Form;
import com.monindo.protocol.modbus.cli.ui.Operations.Operation;
import com.monindo.protocol.modbus.cli.ui.Operations.Reach;
import java.io.IOException;
import java.io.PrintWriter;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.stream.Stream;

/**
 * Runs the operations of the page, each as one command of the CLI in one thread. Reads run beside each other; changes
 * run one at a time. On a serial line the reads share one client, and a check of the device has the line alone.
 * Thread-safe.
 */
final class Jobs implements AutoCloseable {

    /** The most jobs that run at the same time. */
    static final int MAX_RUNNING = 8;
    /** The most jobs that are kept. */
    static final int MAX_KEPT = 50;
    /** How long a question waits for the person. */
    static final Duration ANSWER = Duration.ofMinutes(5);
    /** The longest run of a job that is not a server. */
    static final Duration LONGEST = Duration.ofHours(24);
    /** How long the stop waits for the reads, and for the changes, which can have values to put back. */
    private static final Duration STOP_READS = Duration.ofSeconds(10);
    private static final Duration STOP_CHANGES = Duration.ofMinutes(5);
    private static final Duration LOOK = Duration.ofMillis(300);
    /** How long a change of the site waits for the end of the jobs. */
    private static final Duration MOVE_WAIT = Duration.ofMinutes(2);
    private static final Duration CHANGE_WAIT = Duration.ofSeconds(10);
    private static final JsonReader.Limits LARGE = new JsonReader.Limits(64 << 20, 64, 20_000_000, 1 << 20);
    private static final int MAX_NOTE = 8192;
    private static final long FAST = 100_000_000L;

    /** What a run of the command needs. */
    private record Run(Job job, CommandLines lines, Desk.Place place, Path directory, boolean writes) {
    }

    private final Host host;
    private final Desk desk;
    private final Store store;
    private final SecureRandom random = new SecureRandom();
    private final AtomicLong sequence = new AtomicLong();
    /** Counts the new events; guarded by signal. */
    private long news;
    /** Counts the calls of wake; guarded by signal. */
    private long wakeUps;
    private final Object signal = new Object();
    private final Map<Integer, Job> jobs = new LinkedHashMap<>();
    private final Map<Integer, Thread> threads = new HashMap<>();
    private int last;
    private boolean closed;
    /** Whether the site or the device changes now: nothing starts. */
    private boolean moving;
    /** Tells the pages that the place changed. */
    private Job.Event moved;

    /** The page works on a place that is not open any more. */
    static final class StaleException extends IllegalStateException {
        private static final long serialVersionUID = 1;

        StaleException() {
            super("another page changed the site, the device or its settings. This page shows them now. Nothing was "
                    + "sent: look at the device, then try again");
        }
    }

    /** Jobs work on the device, so the site cannot change. */
    static final class BlockedException extends IllegalStateException {
        private static final long serialVersionUID = 1;
        private final ArrayList<Map<String, Object>> tasks;

        BlockedException(List<Job> jobs) {
            super("a task works on the open device: stop it before you change the site, the device or a setting");
            tasks = new ArrayList<>(jobs.stream().map(Job::json).toList());
        }

        List<Map<String, Object>> tasks() {
            return List.copyOf(tasks);
        }
    }

    /** The job that changes a device now, and the targets that a gateway with writes holds. */
    private Job changing;
    private final Map<String, Job> held = new HashMap<>();
    /** The checks of a device, which listen to the anomaly reports of the process: one at a time. */
    private Job checking;

    Jobs(Host host, Desk desk, Store store) {
        this.host = host;
        this.desk = desk;
        this.store = store;
    }

    /**
     * Starts an operation.
     *
     * @param typed what the person typed to confirm, for an operation that needs it at the start
     * @param number the number of the place that the page shows; needed for each operation on the target or the site
     * @throws IllegalArgumentException for arguments that are not valid
     * @throws IllegalStateException when a limit or another job stops it
     */
    Job start(Operation op, Map<String, Object> args, Object typed, Object number) throws IOException {
        Desk.Place place = place(op);
        checkPlace(op, number, place);
        int id;
        synchronized (this) {
            if (closed) {
                throw new IllegalStateException("ui is stopping");
            }
            checkRunning();
            id = ++last;
        }
        Path directory = store.directory(id);
        CommandLines lines;
        Run run;
        boolean taken = false;
        try {
            lines = CommandLines.of(op, args, new Given(directory));
            boolean writes = args.get("allowWrite") instanceof List<?> l && !l.isEmpty()
                    || args.get("allowWriteRole") instanceof List<?> r && !r.isEmpty();
            boolean gateway = op.reach() == Reach.TARGET && op.effect() == Effect.SERVER;
            String name = op.arg("site").isPresent() ? String.valueOf(args.get("site")) : place.name();
            boolean replaces = op.effect() == Effect.LOCAL && (op.typed() || Boolean.TRUE.equals(args.get("force"))
                    && op.arg("site").isPresent());
            if ((replaces || gateway && writes) && !name.equals(typed)) {
                throw new IllegalArgumentException("type the name " + name + " to confirm");
            }
            boolean onLine = Boolean.TRUE.equals(args.get(Operations.ON_LINE.name()));
            int unit = args.get("unit") instanceof Number n ? n.intValue() : place.unit();
            Job job = new Job(id, op, name, place, unit, op.reach() == Reach.TARGET || onLine, CommandLines.shell(shown(op, place, lines, args)),
                    host.clock().instant().toString(), sequence, this::signal);
            run = new Run(job, lines, place, directory, gateway && writes);
            synchronized (this) {
                checkRunning();
                // The place is still the one of the page: a change of the site takes this lock too.
                if (moving) {
                    throw new IllegalStateException("the site changes now: try again");
                }
                if (op.reach() != Reach.NONE && desk.number() != place.number()) {
                    throw new StaleException();
                }
                reserve(run);
                jobs.put(id, job);
            }
            taken = true;
        } finally {
            if (!taken) {
                store.forget(id);
            }
        }
        boolean onLine = Boolean.TRUE.equals(args.get(Operations.ON_LINE.name()));
        Thread t = new Thread(() -> run(run, onLine), "modbus-ui-job-" + id);
        t.setDaemon(true);
        synchronized (this) {
            threads.put(id, t);
            if (closed) {
                // close() did not see this job.
                run.job().stop();
            }
        }
        t.start();
        evict();
        return run.job();
    }

    private Desk.Place place(Operation op) {
        Desk.Place place = desk.place();
        if (op.reach() == Reach.TARGET && place.address().isEmpty()) {
            throw new IllegalArgumentException("connect to a device first");
        }
        return place;
    }

    private static void checkPlace(Operation op, Object number, Desk.Place place) {
        if (op.reach() != Reach.NONE && !(number instanceof Number n && n.longValue() == place.number())) {
            throw new StaleException();
        }
    }

    /**
     * Changes the site, the device or a setting, when no job uses the device. A question that is open gets a no.
     *
     * @param live the number of the job of the live values of the page, which stops; or {@code null}
     * @param stop whether the other jobs stop too; the values that they changed are written back first
     * @param change the change; when it fails, the place stays
     * @throws BlockedException when jobs use the device, and {@code stop} is false: nothing was stopped
     * @throws IllegalStateException when a job does not end in time
     */
    void move(Object live, boolean stop, Runnable change) {
        List<Job> running;
        synchronized (this) {
            if (moving || closed) {
                throw new IllegalStateException("the site changes now: try again");
            }
            running = jobs.values().stream().filter(j -> busy(j) && j.onDevice()).toList();
            List<Job> others = running.stream().filter(j -> !j.asking() && !(j.operation().form() == Form.LINES
                    && live instanceof Number n && n.intValue() == j.id())).toList();
            if (!others.isEmpty() && !stop) {
                throw new BlockedException(others);
            }
            moving = true;
        }
        try {
            running.forEach(Job::stop);
            await(running);
            change.run();
            synchronized (this) {
                long n = sequence.incrementAndGet();
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("seq", n);
                m.put("job", 0);
                m.put("type", "place");
                m.put("data", desk.number());
                moved = new Job.Event(n, "place", Json.write(m, false));
            }
        } finally {
            synchronized (this) {
                moving = false;
            }
        }
        signal();
    }

    /** Whether a job works still; true also before its thread starts. Call it with the lock. */
    private boolean busy(Job job) {
        return !job.ended() || threads.containsKey(job.id());
    }

    private synchronized void await(List<Job> running) {
        long end = System.nanoTime() + MOVE_WAIT.toNanos();
        while (running.stream().anyMatch(this::busy)) {
            long left = (end - System.nanoTime()) / 1_000_000;
            if (left <= 0) {
                throw new IllegalStateException("a task did not end: the site stays. Look at it in Activity");
            }
            try {
                wait(left);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("ui is stopping", e);
            }
        }
    }

    /** The line that a person can copy, without a start. */
    String line(Operation op, Map<String, Object> args, Object number) {
        Desk.Place place = place(op);
        checkPlace(op, number, place);
        return CommandLines.shell(shown(op, place, CommandLines.of(op, args, new Given(null)), args));
    }

    /** Takes what the run must have for itself. Call it with the lock. */
    private void reserve(Run run) {
        Operation op = run.job().operation();
        String target = run.place().address();
        if (op.effect() == Effect.CHANGE || op.effect() == Effect.LONG_CHANGE) {
            checkHeld(target);
        }
        if (op.effect() == Effect.LONG_CHANGE) {
            checkChanging();
        }
        if (run.writes()) {
            checkHeld(target);
            checkChanging();
        }
        if (op.name().startsWith("probe") && checking != null) {
            throw new IllegalStateException("task " + checking.id() + " checks a device: wait for its end");
        }
        // Nothing fails from here.
        if (op.effect() == Effect.LONG_CHANGE) {
            changing = run.job();
        }
        if (run.writes()) {
            held.put(target, run.job());
        }
        if (op.name().startsWith("probe")) {
            checking = run.job();
        }
    }

    private void checkRunning() {
        if (jobs.values().stream().filter(j -> !j.ended()).count() >= MAX_RUNNING) {
            throw new IllegalStateException(MAX_RUNNING + " tasks run already: stop one first");
        }
    }

    private void checkHeld(String target) {
        Job gateway = held.get(target);
        if (gateway != null) {
            throw new IllegalStateException("task " + gateway.id() + " is a gateway that lets its clients write to "
                    + target + ": stop it first");
        }
    }

    private void checkChanging() {
        if (changing != null) {
            throw new IllegalStateException("task " + changing.id() + " (" + changing.operation().title()
                    + ") changes a device: wait for its end");
        }
    }

    private synchronized void release(Job job) {
        if (changing == job) {
            changing = null;
        }
        if (checking == job) {
            checking = null;
        }
        held.values().removeIf(j -> j == job);
        threads.remove(job.id());
        notifyAll();
    }

    /** Takes the turn of a short change. */
    private synchronized boolean turn(Job job) throws InterruptedException {
        long end = System.nanoTime() + CHANGE_WAIT.toNanos();
        while (changing != null) {
            long left = (end - System.nanoTime()) / 1_000_000;
            if (left <= 0 || job.stopping()) {
                return false;
            }
            wait(left);
        }
        changing = job;
        return true;
    }

    private void evict() throws IOException {
        List<Integer> old;
        synchronized (this) {
            old = jobs.values().stream().filter(j -> j.ended() && !j.attention()).map(Job::id)
                    .limit(Math.max(0, jobs.size() - MAX_KEPT)).toList();
            old.forEach(jobs::remove);
        }
        for (int id : old) {
            store.forget(id);
        }
    }

    synchronized Optional<Job> find(Object id) {
        return id instanceof Number n && String.valueOf(n).matches("[0-9]{1,9}")
                ? Optional.ofNullable(jobs.get(Integer.valueOf(String.valueOf(n)))) : Optional.empty();
    }

    /** Whether a job runs, or waits for an answer. */
    synchronized boolean active() {
        return jobs.values().stream().anyMatch(j -> !j.ended());
    }

    // ---- events

    private void signal() {
        synchronized (signal) {
            news++;
            signal.notifyAll();
        }
    }

    /** Ends each wait for events now, so that a stream whose reader is gone sees it. */
    void wake() {
        synchronized (signal) {
            wakeUps++;
            signal.notifyAll();
        }
    }

    /**
     * Waits for events after a number.
     *
     * @param max the most events to give
     * @return the events in order; empty after the time
     */
    List<Job.Event> events(long after, int max, Duration wait) throws InterruptedException {
        long end = System.nanoTime() + wait.toNanos();
        long wakes;
        synchronized (signal) {
            wakes = wakeUps;
        }
        while (true) {
            long seen;
            synchronized (signal) {
                seen = news;
            }
            List<Job.Event> found = new ArrayList<>();
            List<Job> all;
            Job.Event change;
            synchronized (this) {
                all = List.copyOf(jobs.values());
                change = moved;
            }
            all.forEach(j -> j.after(after, found));
            if (change != null && change.sequence() > after) {
                found.add(change);
            }
            if (!found.isEmpty()) {
                found.sort(java.util.Comparator.comparingLong(Job.Event::sequence));
                return found.size() > max ? found.subList(0, max) : found;
            }
            synchronized (signal) {
                long left = (end - System.nanoTime()) / 1_000_000;
                if (left <= 0 || wakeUps != wakes) {
                    return List.of();
                }
                if (news == seen) {
                    signal.wait(Math.min(left, 1000));
                }
            }
        }
    }

    // ---- the run

    private void run(Run run, boolean onLine) {
        Job job = run.job();
        int code = ExitCode.INTERNAL.code();
        try {
            code = job.operation().effect() == Effect.CHANGE ? change(run) : execute(run, onLine, asking(run), true);
            results(run);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (IOException | RuntimeException e) {
            job.event("note", "error: " + Text.oneLine(String.valueOf(e.getMessage())));
        } finally {
            release(job);
            job.state(code == 0 || code == ExitCode.PARTIAL.code() ? "done" : "failed", code);
            synchronized (this) {
                // A change of the site waits for the end of the job, which is now.
                notifyAll();
            }
        }
    }

    /**
     * A short change: the command plans it and is refused, the person looks at the plan, then the command runs again
     * and sends only if its plan is still the same.
     */
    private int change(Run run) throws InterruptedException, IOException {
        Job job = run.job();
        AtomicReference<List<Change>> plan = new AtomicReference<>();
        int planned = execute(run, false, capture(plan), true);
        List<Change> wanted = plan.get();
        if (wanted == null) {
            return planned;
        }
        if (!job.ask(token(), changes(wanted), ANSWER.toMillis())) {
            job.event("outcome", Map.of("sent", false, "reason", "Not confirmed. Nothing was sent."));
            return ExitCode.REFUSED.code();
        }
        synchronized (this) {
            checkHeld(run.place().address());
        }
        if (!turn(job)) {
            job.event("outcome", Map.of("sent", false, "reason", "Another change runs. Nothing was sent."));
            return ExitCode.REFUSED.code();
        }
        AtomicReference<List<Change>> second = new AtomicReference<>();
        int code = execute(run, false, new Confirmer() {
            @Override
            public Optional<Boolean> ask(String question) {
                return Optional.of(false);
            }

            @Override
            public Optional<Boolean> ask(List<Change> now, String question) {
                second.set(now);
                return Optional.of(now.equals(wanted));
            }
        }, false);
        List<Change> now = second.get();
        if (now == null || !now.equals(wanted)) {
            job.event("outcome", Map.of("sent", false, "reason", now == null
                    ? "The device has nothing to change any more, or does not answer. Nothing was sent."
                    : "The change is not the one that you confirmed: a value before is different now. Plan it again. "
                            + "Nothing was sent."));
            return ExitCode.REFUSED.code();
        }
        job.event("outcome", Map.of("sent", code == 0, "reason", code == 0 ? "Sent, and the device accepted it."
                : "The change failed, or only a part was done. Read the notes and the audit trail."));
        return code;
    }

    private static Confirmer capture(AtomicReference<List<Change>> plan) {
        return new Confirmer() {
            @Override
            public Optional<Boolean> ask(String question) {
                return Optional.of(false);
            }

            @Override
            public Optional<Boolean> ask(List<Change> changes, String question) {
                plan.set(changes);
                return Optional.of(false);
            }
        };
    }

    /** The confirmer of a long change: the command waits for the person. Every other operation gets no answer. */
    private Confirmer asking(Run run) {
        if (run.job().operation().effect() != Effect.LONG_CHANGE) {
            return question -> Optional.empty();
        }
        return new Confirmer() {
            @Override
            public Optional<Boolean> ask(String question) {
                return Optional.of(false);
            }

            @Override
            public Optional<Boolean> ask(List<Change> plan, String question) {
                try {
                    return Optional.of(run.job().ask(token(), changes(plan), ANSWER.toMillis()));
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return Optional.of(false);
                }
            }
        };
    }

    private String token() {
        byte[] b = new byte[16];
        random.nextBytes(b);
        return HexFormat.of().formatHex(b);
    }

    private List<Map<String, Object>> changes(List<Change> plan) {
        return plan.stream().map(c -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("unit", c.unit());
            m.put("service", c.service());
            m.put("point", c.point().orElse(null));
            m.put("table", c.table().map(t -> (Object) t.label()).orElse(null));
            m.put("address", c.address().isPresent() ? c.address().getAsInt() : null);
            m.put("before", c.before());
            m.put("after", c.after());
            m.put("beforeValue", before(c));
            m.put("afterValue", c.value().orElse(null));
            m.put("request", c.fields());
            m.put("summary", c.summary());
            return m;
        }).toList();
    }

    /** The value before, in the units of the point, when the map gives the same value after as the change has. */
    private Object before(Change c) {
        if (c.point().isEmpty() || c.value().isEmpty()) {
            return null;
        }
        String name = c.point().get();
        return desk.value(name, c.unit(), c.after()).filter(v -> v instanceof Number
                && new BigDecimal(v.toString()).compareTo(c.value().get()) == 0)
                .flatMap(v -> desk.value(name, c.unit(), c.before())).orElse(null);
    }

    /** Runs the command once, with its share of a serial line. */
    private int execute(Run run, boolean onLine, Confirmer confirmer, boolean first)
            throws InterruptedException, IOException {
        Job job = run.job();
        Operation op = job.operation();
        Optional<Line> line = op.reach() == Reach.TARGET || onLine
                ? run.place().line() : Optional.empty();
        boolean alone = op.alone() || onLine;
        // A watch takes the line for each poll only.
        boolean turns = op.form() == Form.LINES;
        if (line.isPresent() && !turns) {
            boolean told = false;
            while (!(alone ? line.get().alone(LOOK) : line.get().share(LOOK))) {
                if (job.stopping()) {
                    return ExitCode.REFUSED.code();
                }
                if (!told) {
                    told = true;
                    job.event("note", "waiting: another task uses the serial line");
                }
            }
        }
        try {
            return command(run, onLine, confirmer, first, alone ? Optional.empty() : line);
        } finally {
            if (line.isPresent() && !turns) {
                if (alone) {
                    line.get().end();
                } else {
                    line.get().leave();
                }
            }
        }
    }

    private int command(Run run, boolean onLine, Confirmer confirmer, boolean first,
            Optional<Line> shared) throws IOException {
        Job job = run.job();
        Operation op = job.operation();
        List<String> args = new ArrayList<>(options(op, run.place(), onLine));
        List<String> own = run.lines().real();
        int end = own.indexOf("--");
        if ((end < 0 ? own : own.subList(0, end)).stream().anyMatch(a -> a.startsWith("--unit="))) {
            args.removeIf(a -> a.startsWith("--unit="));
        }
        args.addAll(own);
        // The skills of the project are those of the directory where ui started.
        boolean here = op.command().get(0).equals("skills");
        Host own2 = host.forJob(confirmer, job::onStop, here ? host.directory() : run.directory(), progress(job),
                shared);
        String inside = run.directory() + java.io.File.separator;
        try (Sink out = sink(run); Sink err = new Sink(true, l -> note(job, l.replace(inside, ""), first))) {
            int code;
            try (PrintWriter o = new PrintWriter(out, true); PrintWriter e = new PrintWriter(err, true)) {
                code = Main.run(args.toArray(String[]::new), o, e, false, own2);
            }
            result(op, job, out.text());
            return code;
        }
    }

    private static List<String> options(Operation op, Desk.Place place, boolean onLine) {
        List<String> args = new ArrayList<>();
        switch (op.form()) {
            case JSON -> args.add("--output=json");
            case LINES -> args.add("--output=jsonl");
            case TEXT -> { }
        }
        switch (op.reach()) {
            case TARGET -> {
                args.addAll(place.target());
                args.addAll(place.settings());
            }
            case SITE -> args.addAll(place.site());
            case NONE -> { }
        }
        if (onLine) {
            args.addAll(place.targetKeys());
        }
        // A lock of the start, and every read: nothing can be changed.
        if (op.reach() == Reach.TARGET && (place.readOnly() || op.effect() == Effect.READ)) {
            args.add("--read-only");
        }
        return args;
    }

    private static List<String> shown(Operation op, Desk.Place place, CommandLines lines, Map<String, Object> args) {
        List<String> words = new ArrayList<>(options(op, place, Boolean.TRUE.equals(args.get("line"))));
        words.removeIf(w -> w.startsWith("--output=") || w.equals("--read-only") && !place.readOnly());
        List<String> own = lines.shown();
        if (own.stream().anyMatch(a -> a.startsWith("--unit="))) {
            words.removeIf(a -> a.startsWith("--unit="));
        }
        words.addAll(own);
        return words;
    }

    private static void note(Job job, String line, boolean first) {
        // The plan of a short change is always refused: the page says what happened in its own words.
        if (line.isBlank() || line.endsWith("not confirmed. Nothing was sent.")
                && job.operation().effect() == Effect.CHANGE) {
            return;
        }
        if (first || !line.startsWith("note: ")) {
            job.event("note", line.length() > MAX_NOTE ? line.substring(0, MAX_NOTE) + "…" : line);
        }
    }

    /** The progress of a command. Of a fast one, some steps are left out: each new step replaces the last. */
    private static Consumer<Map<String, Object>> progress(Job job) {
        AtomicLong before = new AtomicLong(System.nanoTime() - FAST);
        return m -> {
            Object kind = m.get("kind");
            if ("not-restored".equals(kind) && m.get("items") instanceof List<?> l) {
                job.notBack(l);
            }
            if ("scan".equals(kind) || "poll".equals(kind)) {
                long now = System.nanoTime();
                if (now - before.get() < FAST) {
                    return;
                }
                before.set(now);
            }
            job.event("progress", m);
        };
    }

    private Sink sink(Run run) throws IOException {
        Job job = run.job();
        return switch (job.operation().form()) {
            case JSON -> new Sink(false, l -> { });
            case TEXT -> job.operation().effect() == Effect.SERVER ? new Sink(true, l -> job.event("note", l))
                    : new Sink(false, l -> { });
            case LINES -> {
                Recorder csv = new Recorder(run.directory().resolve("watch.csv"));
                store.result(csv.file(), job.id()).ifPresent(e -> job.event("file", e.json()));
                yield new Sink(true, l -> {
                    try {
                        Map<String, Object> value = JsonReader.readObject(l);
                        job.event("line", value);
                        csv.add(value);
                    } catch (JsonException e) {
                        job.event("note", Text.oneLine(l));
                    }
                });
            }
        };
    }

    private static void result(Operation op, Job job, String text) {
        if (text.isBlank()) {
            return;
        }
        if (text.length() > Job.MAX_RESULT) {
            job.event("note", "error: the result is too large for the page: ask for less, or use the command line");
            return;
        }
        if (op.form() == Form.TEXT) {
            job.event("result", text);
            return;
        }
        try {
            Object doc = JsonReader.read(text, LARGE);
            if (doc instanceof Map<?, ?> m && (m.containsKey("notRestoredItems") ? m.get("notRestoredItems")
                    : m.get("notRestored")) instanceof List<?> l && !l.isEmpty()) {
                job.notBack(l);
            }
            job.event("result", doc);
        } catch (JsonException e) {
            job.event("note", Text.oneLine(text));
        }
    }

    /** Offers the files that the command wrote. */
    private void results(Run run) throws IOException {
        List<Path> files;
        try (Stream<Path> all = Files.list(run.directory())) {
            files = all.filter(p -> !CommandLines.name(p).startsWith("in-")).sorted().toList();
        }
        for (Path p : files) {
            if (run.job().operation().form() != Form.LINES) {
                store.result(p, run.job().id()).ifPresent(e -> run.job().event("file", e.json()));
            }
        }
    }

    /** The files and names that the arguments of a job point to. Without a directory, only names are made. */
    private final class Given implements CommandLines.Files {

        private final Path directory;

        Given(Path directory) {
            this.directory = directory;
        }

        @Override
        public CommandLines.Named file(String id, String argument) {
            Store.Entry e = store.find(id).orElseThrow(() -> new IllegalArgumentException(
                    "the file is not there any more: choose it again"));
            String name = "in-" + argument + "-" + e.name();
            if (directory != null) {
                try {
                    Files.copy(e.path(), directory.resolve(name));
                } catch (IOException x) {
                    throw new IllegalArgumentException("the file cannot be read", x);
                }
            }
            return new CommandLines.Named(name, e.name());
        }

        @Override
        public CommandLines.Named tls(String name) {
            Path p = desk.certificate(name);
            return new CommandLines.Named(p.toString(), CommandLines.name(p));
        }

        @Override
        public CommandLines.Named newSet(String name) {
            return new CommandLines.Named(desk.newSet(name).toString(), name);
        }

        @Override
        public CommandLines.Named serve(long number) {
            Path p = desk.serveFile(number);
            return new CommandLines.Named(p.toString(), CommandLines.name(p));
        }
    }

    /** Stops the jobs that run longer than they may. */
    void reap() {
        List<Job> all;
        synchronized (this) {
            all = List.copyOf(jobs.values());
        }
        java.time.Instant oldest = host.clock().instant().minus(LONGEST);
        all.stream().filter(j -> !j.ended() && j.operation().effect() != Effect.SERVER
                && java.time.Instant.parse(String.valueOf(j.json().get("started"))).isBefore(oldest))
                .forEach(Job::stop);
    }

    /**
     * Stops every job, and waits for its end: a short time for the reads, longer for a change, which can have values to
     * put back.
     */
    @Override
    public void close() {
        Map<Job, Thread> running = new LinkedHashMap<>();
        synchronized (this) {
            closed = true;
            jobs.values().stream().filter(j -> threads.containsKey(j.id()))
                    .forEach(j -> running.put(j, threads.get(j.id())));
        }
        running.keySet().forEach(Job::stop);
        long begin = System.nanoTime();
        for (Map.Entry<Job, Thread> e : running.entrySet()) {
            Effect effect = e.getKey().operation().effect();
            Duration most = effect == Effect.CHANGE || effect == Effect.LONG_CHANGE ? STOP_CHANGES : STOP_READS;
            long left = most.toMillis() - (System.nanoTime() - begin) / 1_000_000;
            try {
                e.getValue().join(Math.max(1, left));
            } catch (InterruptedException x) {
                Thread.currentThread().interrupt();
                return;
            }
        }
        desk.close();
    }

    /** Writes the values of a watch as CSV, up to a size. */
    private static final class Recorder {

        private static final long MAX = 32L << 20;
        private static final List<String> COLUMNS = List.of("time", "point", "unit", "address", "value", "error");
        private final Path file;
        private long size;

        Recorder(Path file) throws IOException {
            this.file = file;
            Files.createFile(file, com.monindo.protocol.modbus.cli.config.SecureFiles.fileAttributes(
                    file.toAbsolutePath()));
            write(Csv.line(COLUMNS));
        }

        Path file() {
            return file;
        }

        void add(Map<String, Object> value) {
            List<Object> row = new ArrayList<>();
            COLUMNS.forEach(c -> row.add(value.get(c)));
            try {
                write(Csv.line(row));
            } catch (IOException e) {
                size = MAX;
            }
        }

        private void write(String line) throws IOException {
            if (size + line.length() < MAX) {
                Files.writeString(file, line, java.nio.file.StandardOpenOption.APPEND);
                size += line.length();
            }
        }
    }
}
