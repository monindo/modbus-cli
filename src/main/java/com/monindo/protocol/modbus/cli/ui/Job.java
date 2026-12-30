package com.monindo.protocol.modbus.cli.ui;

import com.monindo.protocol.modbus.cli.json.Json;
import com.monindo.protocol.modbus.cli.ui.Operations.Operation;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Predicate;

/** One run of an operation, with its events. Thread-safe. */
final class Job {

    /** The most events of a job that are kept. */
    static final int MAX_EVENTS = 10_000;
    /** The most characters of the events of a job that are kept. */
    static final long MAX_CHARS = 16L << 20;
    /** The longest result. */
    static final int MAX_RESULT = 16 << 20;
    private static final String DROPPED = "dropped";
    /** These events stay when older ones go: the page needs them after a reload. */
    private static final Set<String> KEPT = Set.of("state", "question", "result", "file", "outcome", "read", DROPPED);

    /** One event, already written as JSON. */
    record Event(long sequence, String type, String json) {
    }

    /** What a person has to answer. */
    record Question(String id, boolean typed) {
    }

    private final int id;
    private final Operation operation;
    private final String device;
    private final Desk.Place place;
    private final int unit;
    private final boolean onDevice;
    private final String shown;
    private final String started;
    private final AtomicLong sequence;
    private final Runnable signal;
    private final Deque<Event> events = new ArrayDeque<>();
    private long chars;
    private long dropped;
    private String state = "running";
    private boolean attention;
    private List<Object> notBack = List.of();

    private final List<Runnable> stops = new ArrayList<>();
    private final AtomicBoolean stopping = new AtomicBoolean();
    private Question question;
    private Boolean answer;

    /**
     * Makes a job, which runs.
     *
     * @param device the name of the site or device, for a person
     * @param unit the unit of its requests
     * @param onDevice whether it uses the device or its line
     */
    Job(int id, Operation operation, String device, Desk.Place place, int unit, boolean onDevice, String shown,
            String started, AtomicLong sequence, Runnable signal) {
        this.id = id;
        this.operation = operation;
        this.device = device;
        this.place = place;
        this.unit = unit;
        this.onDevice = onDevice;
        this.shown = shown;
        this.started = started;
        this.sequence = sequence;
        this.signal = signal;
        state("running", null);
    }

    int id() {
        return id;
    }

    Operation operation() {
        return operation;
    }

    /** The name of the device or site that the job works on. */
    String device() {
        return device;
    }

    synchronized boolean ended() {
        return state.equals("done") || state.equals("failed");
    }

    /** Whether the person must still read that something was not put back. */
    synchronized boolean attention() {
        return attention;
    }

    /** Whether the job uses the open device or its line: the site cannot change while it runs. */
    boolean onDevice() {
        return onDevice;
    }

    /** Whether the job waits for the answer of the person. */
    synchronized boolean asking() {
        return question != null;
    }

    /** Keeps the values that are not back in the device, until the person says that they read them. */
    synchronized void notBack(List<?> values) {
        attention = true;
        notBack = List.copyOf(values);
    }

    /** The person read the values that are not back. */
    void read() {
        synchronized (this) {
            attention = false;
        }
        event("read", true);
    }

    /** Adds an event. */
    void event(String type, Object data) {
        synchronized (this) {
            add(type, data);
            if (events.size() > MAX_EVENTS || chars > MAX_CHARS) {
                trim();
                // A job can run for hours without a change of its state: the page learns here what is gone.
                add(DROPPED, dropped);
            }
        }
        signal.run();
    }

    private void add(String type, Object data) {
        Map<String, Object> m = new LinkedHashMap<>();
        long n = sequence.incrementAndGet();
        m.put("seq", n);
        m.put("job", id);
        m.put("type", type);
        m.put("data", data);
        String json = Json.write(m, false);
        events.addLast(new Event(n, type, json));
        chars += json.length();
    }

    private void trim() {
        remove(e -> e.type().equals(DROPPED), 0, 0);
        dropped += remove(e -> !KEPT.contains(e.type()), MAX_EVENTS * 9 / 10, MAX_CHARS * 9 / 10);
    }

    /** Removes the oldest events that fit, until the rest is inside both limits. */
    private int remove(Predicate<Event> fits, int most, long mostChars) {
        int removed = 0;
        for (Iterator<Event> i = events.iterator(); i.hasNext()
                && (events.size() > most || chars > mostChars);) {
            Event e = i.next();
            if (fits.test(e)) {
                chars -= e.json().length();
                removed++;
                i.remove();
            }
        }
        return removed;
    }

    /** Changes the state, and tells the page. */
    void state(String next, Integer code) {
        Map<String, Object> m;
        synchronized (this) {
            state = next;
            m = json();
        }
        m.put("code", code);
        event("state", m);
    }

    synchronized Map<String, Object> json() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("job", id);
        m.put("operation", operation.name());
        m.put("title", operation.title());
        m.put("view", operation.view());
        m.put("effect", operation.effect().name());
        m.put("device", device);
        m.put("site", place.site().isEmpty() ? null : place.name());
        m.put("unit", unit);
        m.put("line", shown);
        m.put("started", started);
        m.put("state", state);
        m.put("dropped", dropped);
        m.put("attention", attention);
        m.put("notBack", notBack);
        return m;
    }

    /** Adds the events after a number to a list. */
    synchronized void after(long number, List<Event> into) {
        for (Iterator<Event> i = events.descendingIterator(); i.hasNext();) {
            Event e = i.next();
            if (e.sequence() <= number) {
                return;
            }
            into.add(e);
        }
    }

    // ---- stop

    /** Registers what a stop does. A stop that came before runs it now. */
    Runnable onStop(String name, Runnable action) {
        synchronized (stops) {
            if (!stopping.get()) {
                stops.add(action);
                return () -> {
                    synchronized (stops) {
                        stops.remove(action);
                    }
                };
            }
        }
        run(name, action);
        return () -> { };
    }

    private static void run(String name, Runnable action) {
        Thread t = new Thread(action, name);
        t.setDaemon(true);
        t.start();
    }

    boolean stopping() {
        return stopping.get();
    }

    /** Asks the command to stop. It finishes its duty: a value to put back, a connection to close. */
    void stop() {
        List<Runnable> actions;
        synchronized (stops) {
            if (!stopping.compareAndSet(false, true)) {
                return;
            }
            actions = List.copyOf(stops);
        }
        if (!ended()) {
            state("stopping", null);
        }
        actions.forEach(a -> run("modbus-ui-stop", a));
        synchronized (this) {
            notifyAll();
        }
    }

    // ---- the answer of the person

    /**
     * Shows the changes and waits for the person.
     *
     * @return the answer: no after the time, and when the job is asked to stop
     */
    boolean ask(String identifier, List<Map<String, Object>> changes, long millis) throws InterruptedException {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", identifier);
        m.put("device", device);
        m.put("typed", operation.typed());
        m.put("changes", changes);
        m.put("seconds", millis / 1000);
        synchronized (this) {
            question = new Question(identifier, operation.typed());
            answer = null;
        }
        state("asking", null);
        event("question", m);
        long end = System.nanoTime() + millis * 1_000_000;
        boolean yes;
        synchronized (this) {
            long left = millis;
            while (answer == null && left > 0 && !stopping.get()) {
                wait(left);
                left = (end - System.nanoTime()) / 1_000_000;
            }
            yes = Boolean.TRUE.equals(answer) && !stopping.get();
            question = null;
        }
        if (!stopping.get()) {
            state("running", null);
        }
        return yes;
    }

    /**
     * Answers the question of the job.
     *
     * @param typed what the person typed, for an operation that needs the name of the device
     * @return an error, or {@code null}
     */
    synchronized String answer(Object identifier, boolean yes, Object typed) {
        if (question == null || !question.id().equals(identifier)) {
            return "this question is not open: it was answered, or its time is over";
        }
        if (yes && question.typed() && !device.equals(typed)) {
            return "type the name " + device + " to confirm";
        }
        answer = yes;
        notifyAll();
        return null;
    }
}
