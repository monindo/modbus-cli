package com.monindo.protocol.modbus.cli.command;

import com.monindo.protocol.modbus.CoilValues;
import com.monindo.protocol.modbus.ModbusException;
import com.monindo.protocol.modbus.ModbusExceptionResponse;
import com.monindo.protocol.modbus.RegisterValues;
import com.monindo.protocol.modbus.UnitId;
import com.monindo.protocol.modbus.cli.CliException;
import com.monindo.protocol.modbus.cli.Context;
import com.monindo.protocol.modbus.cli.Session;
import com.monindo.protocol.modbus.cli.command.ProbeReport.Answer;
import com.monindo.protocol.modbus.cli.command.ProbeReport.Verdict;
import com.monindo.protocol.modbus.cli.command.ProbeTarget.Step;
import com.monindo.protocol.modbus.cli.safety.Change;
import com.monindo.protocol.modbus.cli.safety.SafetyGate;
import com.monindo.protocol.modbus.client.ModbusClient;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.IntStream;

/**
 * The writes of {@code probe-write}: each check writes other items, reads them back, then puts the items before back.
 * It writes only over items that the run knows: those before, or those that it wrote. After a stop or a failure of the
 * audit trail it starts no check, but it still puts back.
 */
final class ProbeWriter {

    /** The most writes that put one target back, when the device answers them. */
    private static final int MAX_TRIES = 8;
    /** How long the way back after one check waits for a device that does not answer. */
    private static final Duration BACK_TIME = Duration.ofSeconds(3);
    /** How long the last look waits for it, after {@link #lateTime}. */
    private static final Duration LAST_TIME = Duration.ofSeconds(10);
    private static final Duration LATE_TIME = Duration.ofSeconds(3);
    private static final Duration PAUSE = Duration.ofMillis(250);

    private final Context context;
    private final SafetyGate gate;
    private final ProbeReport report;
    private final UnitId unit;
    private final List<Change> sent = new ArrayList<>();
    private final Set<ProbeTarget> touched = new HashSet<>();
    /** The targets that are not in their state before, with the reason. */
    private final Map<ProbeTarget, String> left = new LinkedHashMap<>();
    private final Set<Integer> works = new HashSet<>();
    private final Set<Integer> refused = new HashSet<>();
    /** The targets with a write that got no answer, with the time of the last one: the device can still do it. */
    private final Map<ProbeTarget, Long> unanswered = new LinkedHashMap<>();
    /** The targets where such a write arrived after its time limit. */
    private final Set<ProbeTarget> late = new HashSet<>();
    /** The targets that were written and not yet seen back, with their items before. The stop reads it. */
    private final Map<ProbeTarget, List<Integer>> open = new ConcurrentHashMap<>();
    private CliException auditFailure;
    /** The targets of the run. The stop reads it. */
    private volatile List<ProbeTarget> all = List.of();

    ProbeWriter(Context context, SafetyGate gate, ProbeReport report, UnitId unit) {
        this.context = context;
        this.gate = gate;
        this.report = report;
        this.unit = unit;
    }

    /** The changes of a run, for the dry run and the confirmation: each write, then its way back. */
    static List<Change> plan(int unit, List<ProbeTarget> targets) {
        List<Change> plan = new ArrayList<>();
        for (ProbeTarget t : targets) {
            for (Step s : t.steps()) {
                plan.add(change(unit, t, s.function(), 0, Arrays.copyOf(t.before(), s.count()), s.test(), "write"));
                plan.add(change(unit, t, s.function(), 0, s.test(), Arrays.copyOf(t.before(), s.count()), "put back"));
            }
        }
        return plan;
    }

    private static Change change(int unit, ProbeTarget t, int function, int offset, int[] from, int[] to,
            String verb) {
        int address = t.address + offset;
        // The fields that 'undo' reads: table, address, items before and items sent.
        return new Change(unit, "probe-write", Optional.empty(), Optional.of(t.table), OptionalInt.of(address),
                list(from), list(to), Optional.empty(), Map.of("function", function), verb + " " + list(to) + " to "
                        + t.table.label() + ":" + address + " with function " + function);
    }

    private static List<Integer> list(int[] items) {
        return Arrays.stream(items).boxed().toList();
    }

    // ---- the run

    void run(List<ProbeTarget> targets) {
        all = List.copyOf(targets);
        try {
            for (ProbeTarget t : targets) {
                for (Step s : t.steps()) {
                    String name = s.check() + " " + t.where(s.count());
                    if (stopping()) {
                        report.skipped(name, auditFailure != null ? "the audit trail failed" : "stopped");
                    } else if (left.containsKey(t)) {
                        report.skipped(name, left.get(t));
                    } else {
                        step(t, s);
                    }
                }
            }
        } finally {
            lastLook(targets.stream().filter(touched::contains).toList());
        }
    }

    private boolean stopping() {
        return auditFailure != null || context.session().stopped();
    }

    private void step(ProbeTarget t, Step s) {
        Answer<int[]> look = read(t);
        if (look.ok() && !t.original(look.value()) && t.ours(look.value()) && unanswered.containsKey(t)) {
            // An earlier write arrived after its time limit.
            late.add(t);
            back(t, s);
            look = read(t);
        }
        if (!look.ok() || !t.original(look.value())) {
            String why = look.ok() ? foreign(t, look.value()) : unreadable(look);
            left.put(t, why);
            report.skipped(s.check() + " " + t.where(s.count()), why);
            return;
        }
        touched.add(t);
        Answer<int[]> answer = send(t, s.function(), 0, Arrays.copyOf(t.before(), s.count()), s.test(), "write");
        Answer<int[]> now = read(t);
        Verdict v = verdict(t, s, answer, now);
        if (v.outcome().equals(ProbeReport.PASS)) {
            works.add(s.function());
        } else if (answer.code() == 1) {
            refused.add(s.function());
        }
        back(t, s);
        report.check(s.check(), s.function(), t.where(s.count()), "the device holds the new value, or exception 1", v,
                now.ok() ? list(now.value()) : null);
    }

    private static Verdict verdict(ProbeTarget t, Step s, Answer<int[]> answer, Answer<int[]> now) {
        boolean holds = now.ok() && Arrays.equals(Arrays.copyOf(now.value(), s.count()), s.test())
                && Arrays.equals(Arrays.copyOfRange(now.value(), s.count(), t.count),
                        Arrays.copyOfRange(t.before(), s.count(), t.count));
        if (!answer.ok()) {
            Verdict v = ProbeReport.failure(answer.failure());
            if (holds) {
                return v.as(ProbeReport.FAIL, "the device holds the new value all the same");
            }
            if (answer.code() == 1 && s.function() == 22) {
                return v.because("the device does not have the function: keep maskWrite off in an application");
            }
            return answer.code() == 2 ? v.as(ProbeReport.NOT_APPLICABLE, "the device refuses writes at this address")
                    : v;
        }
        if (!now.ok()) {
            return ProbeReport.failure(now.failure()).because("the write was confirmed, but its effect cannot be read");
        }
        if (!holds) {
            return new Verdict(ProbeReport.FAIL, "the device holds " + ProbeReport.text(list(now.value()).toString()),
                    "it confirmed the write of " + ProbeReport.text(list(s.test()).toString()));
        }
        if (s.function() == 23 && !Arrays.equals(answer.value(), s.test())) {
            return new Verdict(ProbeReport.FAIL, "the answer holds " + ProbeReport.text(list(answer.value())
                    .toString()), "function 23 writes first, then reads");
        }
        return new Verdict(ProbeReport.PASS, "the new value", "");
    }

    // ---- the way back

    /** What one look at a target found, after at most one try to put it back. */
    private enum Found { ORIGINAL, FOREIGN, TRY_AGAIN, WAIT }

    /** Puts a target back after a check. What is not back goes to {@link #left}: {@link #lastLook} tries it again. */
    private void back(ProbeTarget t, Step s) {
        long end = System.nanoTime() + BACK_TIME.toNanos();
        int tries = 0;
        int answered = 0;
        while (true) {
            Found found = lookAndPutBack(t, s, tries, false);
            if (found == Found.ORIGINAL || found == Found.FOREIGN) {
                return;
            }
            tries++;
            answered += found == Found.TRY_AGAIN ? 1 : 0;
            // After a stop, the last look does the rest.
            if (stopping() && tries > 1 || answered > MAX_TRIES || System.nanoTime() - end > 0) {
                return;
            }
            if (found == Found.WAIT) {
                pause(PAUSE);
            }
        }
    }

    /**
     * One read, then one write if the items are not those before. It keeps {@link #left} and {@link #open} current.
     *
     * @param tries how many looks at this target were before: each one takes the next function
     * @param seenBack whether the target was seen in its state before after its last write
     */
    private Found lookAndPutBack(ProbeTarget t, Step s, int tries, boolean seenBack) {
        Answer<int[]> now = read(t);
        if (!now.ok()) {
            left.put(t, unreadable(now));
            return Found.WAIT;
        }
        if (t.original(now.value())) {
            left.remove(t);
            if (!unanswered.containsKey(t)) {
                open.remove(t);
            }
            return Found.ORIGINAL;
        }
        if (!t.ours(now.value())) {
            left.put(t, foreign(t, now.value()));
            return Found.FOREIGN;
        }
        if (seenBack && unanswered.containsKey(t)) {
            late.add(t);
        }
        left.put(t, "the device keeps " + list(now.value()));
        ModbusException failure = putBack(t, s, now.value(), tries);
        return failure == null || refusal(failure) ? Found.TRY_AGAIN : Found.WAIT;
    }

    /**
     * Sends the items before, over the present ones. A value of several registers goes in one request. The items of a
     * range are independent: only those that differ, or one by one when the device has no function for several.
     */
    private ModbusException putBack(ProbeTarget t, Step s, int[] now, int tries) {
        int[] before = t.before();
        int[] differ = IntStream.range(0, t.count).filter(i -> now[i] != before[i]).toArray();
        List<Integer> one = t.table.bits() ? List.of(5, 15) : List.of(6, 16, 23, 22);
        List<Integer> many = t.table.bits() ? List.of(15, 5) : t.independent() ? List.of(16, 23, 6) : List.of(16, 23);
        List<Integer> functions = new ArrayList<>(differ.length == 1 && t.independent() ? one : many);
        // First the function of the check, then those that worked, and last those that the device refused.
        functions.sort(Comparator.comparingInt(f -> refused.contains(f) ? 3 : f == s.function() ? 0
                : works.contains(f) ? 1 : 2));
        int function = functions.get(tries % functions.size());
        if (!t.independent() || differ.length > 1 && function != 5 && function != 6) {
            return send(t, function, 0, now, before, "put back").failure();
        }
        for (int i : differ) {
            ModbusException e = send(t, function, i, new int[] {now[i]}, new int[] {before[i]}, "put back").failure();
            if (e != null) {
                return e;
            }
        }
        return null;
    }

    /**
     * Looks at each target once more, and puts back what is not in its state before. A device can do a write after the
     * time limit: a target with a write that got no answer is looked at until {@link #lateTime} has passed. Each target
     * gets a look, also when the time is over: one that does not answer takes nothing from the others.
     */
    private void lastLook(List<ProbeTarget> targets) {
        report.next();
        long end = System.nanoTime() + LAST_TIME.toNanos() + lateTime().toNanos();
        List<ProbeTarget> wait = new ArrayList<>(targets.stream().filter(open::containsKey).toList());
        Map<ProbeTarget, Integer> answered = new HashMap<>();
        Set<ProbeTarget> sentBack = new HashSet<>();
        for (int round = 0; !wait.isEmpty(); round++) {
            for (ProbeTarget t : List.copyOf(wait)) {
                if (round > 0 && System.nanoTime() - end > 0) {
                    break;
                }
                Found found = lookAndPutBack(t, t.steps().get(0), round, !left.containsKey(t));
                if (found == Found.TRY_AGAIN) {
                    sentBack.add(t);
                } else {
                    sentBack.remove(t);
                }
                Long since = unanswered.get(t);
                boolean quiet = since == null || System.nanoTime() - since > lateTime().toNanos();
                if (found == Found.FOREIGN || found == Found.ORIGINAL && quiet
                        || found == Found.TRY_AGAIN && answered.merge(t, 1, Integer::sum) > MAX_TRIES) {
                    wait.remove(t);
                    if (found == Found.ORIGINAL) {
                        open.remove(t);
                    }
                }
            }
            if (System.nanoTime() - end > 0) {
                break;
            }
            if (!wait.isEmpty()) {
                pause(PAUSE);
            }
        }
        for (ProbeTarget t : wait) {
            // The time ended after a write that the device answered: one read shows its effect.
            Answer<int[]> now = sentBack.contains(t) ? read(t) : null;
            if (now != null && now.ok() && t.original(now.value())) {
                left.remove(t);
            }
            if (unanswered.containsKey(t)) {
                left.putIfAbsent(t, "a write got no answer, and the device can still do it");
            } else if (!left.containsKey(t)) {
                open.remove(t);
            }
        }
        for (ProbeTarget t : targets) {
            if (!open.containsKey(t) && !settled(t) && System.nanoTime() - end > 0) {
                break;
            }
        }
        for (ProbeTarget t : unanswered.keySet()) {
            lateCheck(t);
        }
        report.next();
    }

    /**
     * The last read of a target that was seen in its state before after its last write.
     *
     * @return whether the device answered; a look that fails says nothing new
     */
    private boolean settled(ProbeTarget t) {
        Answer<int[]> now = read(t);
        if (!now.ok()) {
            return false;
        }
        if (t.original(now.value())) {
            // An earlier look got no answer.
            left.remove(t);
        } else if (unanswered.containsKey(t) && t.ours(now.value())) {
            late.add(t);
            back(t, t.steps().get(0));
        } else {
            left.put(t, foreign(t, now.value()));
        }
        return true;
    }

    private void lateCheck(ProbeTarget t) {
        String expected = "the value from before, also after the time limit";
        Verdict v = late.contains(t)
                ? new Verdict(ProbeReport.VARIANT, "a write arrived after the time limit",
                        "the device is slow: give a longer --timeout")
                : left.containsKey(t) ? new Verdict(ProbeReport.NO_ANSWER, "not known", left.get(t))
                : new Verdict(ProbeReport.PASS, "the value from before, " + lateTime().toMillis()
                        + " ms after a write without an answer", "");
        report.check("late-write", t.table.bits() ? 1 : 3, t.where(), expected, v, null);
    }

    /** How long a device can take for a write that it did not answer. */
    private Duration lateTime() {
        Duration timeouts = context.session().timeout().multipliedBy(3);
        return timeouts.compareTo(LATE_TIME) > 0 ? timeouts : LATE_TIME;
    }

    /**
     * The longest time from a stop to the end of the last look: the time limits, the requests of the check under way,
     * and one look at each target after the time limit of the last look, then its last reads. A way back can need one
     * write for each item.
     */
    Duration stopTime() {
        Duration request = context.session().timeout().multipliedBy(context.session().retries() + 2L);
        long most = 0;
        long looks = 0;
        for (ProbeTarget t : all) {
            long writes = t.independent() ? t.count : 1;
            most = Math.max(most, writes);
            looks += 3 + 2 * writes;
        }
        return BACK_TIME.plus(LAST_TIME).plus(lateTime()).plus(request.multipliedBy(8 + 4 * most + looks));
    }

    private static void pause(Duration d) {
        try {
            Thread.sleep(d);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** Whether the device refused the request for good: it did not do it, and will not do it later. */
    private static boolean refusal(ModbusException e) {
        return e instanceof ModbusExceptionResponse r && r.exceptionCode().value() <= 3;
    }

    private static String unreadable(Answer<int[]> a) {
        return "it cannot be read: " + ProbeReport.failure(a.failure()).actual();
    }

    private static String foreign(ProbeTarget t, int[] now) {
        return "it holds " + list(now) + ", which this run did not write. Another program changed it, or the device "
                + "rounds or limits the value. It is left as it is. If nothing else controls it, write "
                + list(t.before()) + " yourself";
    }

    private Answer<int[]> read(ProbeTarget t) {
        return report.ask(c -> Reads.items(c, unit, t.table, t.address, t.count));
    }

    /**
     * Sends one write, from an item of the target on. A failure of the audit trail stops the checks; the request was sent
     * all the same.
     */
    private Answer<int[]> send(ProbeTarget t, int function, int offset, int[] from, int[] to, String verb) {
        Change change = change(unit.value(), t, function, offset, from, to, verb);
        sent.add(change);
        open.put(t, list(t.before()));
        int[][] answer = {to};
        ModbusException[] failure = new ModbusException[1];
        Answer<int[]> a = report.ask(c -> {
            try {
                gate.send(change, sent, x -> {
                    try {
                        answer[0] = request(c, t.address + offset, function, from, to);
                    } catch (ModbusException e) {
                        failure[0] = e;
                        throw e;
                    }
                });
            } catch (CliException e) {
                if (auditFailure == null) {
                    auditFailure = e;
                    context.diagnostic("error: " + e.getMessage() + " No more checks; the values are put back.");
                }
                if (failure[0] != null) {
                    throw failure[0];
                }
            }
            return answer[0];
        });
        if (failure[0] != null && !refusal(failure[0])) {
            unanswered.put(t, System.nanoTime());
        }
        return a;
    }

    private int[] request(ModbusClient c, int a, int function, int[] from, int[] to) {
        switch (function) {
            case 5 -> Session.await(c.writeSingleCoil(unit, a, to[0] != 0));
            case 6 -> Session.await(c.writeSingleRegister(unit, a, to[0]));
            case 15 -> {
                boolean[] bits = new boolean[to.length];
                for (int i = 0; i < bits.length; i++) {
                    bits[i] = to[i] != 0;
                }
                Session.await(c.writeMultipleCoils(unit, a, CoilValues.of(bits)));
            }
            case 16 -> Session.await(c.writeMultipleRegisters(unit, a, RegisterValues.of(to)));
            // Only the bits that differ: the device keeps the others.
            case 22 -> Session.await(c.maskWriteRegister(unit, a, ~(from[0] ^ to[0]) & 0xFFFF, to[0] & (from[0] ^ to[0])));
            case 23 -> {
                return Session.await(c.readWriteMultipleRegisters(unit, a, to.length, a, RegisterValues.of(to)))
                        .toArray();
            }
            default -> throw new IllegalArgumentException("not a write: " + function);
        }
        return to;
    }

    // ---- the result

    /** The setting for functions 06 and 16, as {@code --register-writes} takes it; empty when it is not known. */
    Optional<String> registerWrites() {
        if (works.contains(6) && works.contains(16)) {
            return Optional.of("both");
        }
        if (works.contains(6) && refused.contains(16)) {
            return Optional.of("single");
        }
        return works.contains(16) && refused.contains(6) ? Optional.of("multiple") : Optional.empty();
    }

    /** The failure of the audit trail, if it failed. */
    Optional<CliException> auditFailure() {
        return Optional.ofNullable(auditFailure);
    }

    /** The targets that were written and not yet seen back, as text. Safe from any thread. */
    List<String> notConfirmed() {
        return open.entrySet().stream().map(e -> e.getKey().where() + ", value before " + e.getValue()).sorted()
                .toList();
    }

    /** What is not in its state before: for the report and the terminal. */
    List<Map<String, Object>> notRestored() {
        List<Map<String, Object>> out = new ArrayList<>();
        left.forEach((t, why) -> {
            if (touched.contains(t)) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("target", t.where());
                m.put("before", list(t.before()));
                m.put("reason", ProbeReport.text(why));
                out.add(m);
            }
        });
        return out;
    }

    /** The failure that a request had, or empty: for the reads before the plan. */
    static Optional<String> failure(Answer<int[]> a) {
        ModbusException e = a.failure();
        return e == null ? Optional.empty() : Optional.of("it cannot be read: " + ProbeReport.failure(e).actual());
    }
}
