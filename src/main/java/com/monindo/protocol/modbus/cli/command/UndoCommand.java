package com.monindo.protocol.modbus.cli.command;

import com.monindo.protocol.modbus.ModbusException;
import com.monindo.protocol.modbus.UnitId;
import com.monindo.protocol.modbus.cli.CliException;
import com.monindo.protocol.modbus.cli.Context;
import com.monindo.protocol.modbus.cli.ExitCode;
import com.monindo.protocol.modbus.points.Table;
import com.monindo.protocol.modbus.cli.point.References;
import com.monindo.protocol.modbus.cli.safety.Change;
import com.monindo.protocol.modbus.cli.safety.SafetyGate;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.stream.IntStream;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;

/** {@code undo}: writes back the items before, from the audit trail, when nothing changed them since. */
@Command(name = "undo", description = "Write back what a session changed: by default the last one. An item that "
        + "changed since is left as it is.")
public final class UndoCommand extends BaseCommand {

    @Option(names = "--session", paramLabel = "ID", description = "The session, as 'audit log' shows it.")
    private String session;

    public UndoCommand(Context context) {
        super(context, "undo");
    }

    /** The results of a write that the device refused and did not do. Any other failure says nothing on that. */
    private static final Set<String> REFUSED = Set.of("exception:1", "exception:2", "exception:3");

    /**
     * One line of the trail that can be undone.
     *
     * @param sure whether the device confirmed the write; else nobody knows if it did it, or when
     * @param read whether the items before were read just before the write; a checkout only expects them
     */
    private record Entry(int unit, Table table, int address, List<Integer> before, List<Integer> sent, boolean sure,
            boolean read) {
    }

    @Override
    public Integer call() {
        format();
        SafetyGate gate = new SafetyGate(context, "undo");
        gate.checkAllowed();
        List<Entry> entries = entries(context.session().target().describe());
        // What the device holds now, and what it held before the session, for each item of the session.
        Map<String, Integer> now = new HashMap<>();
        Map<String, Integer> back = new HashMap<>();
        Set<String> changedSince = new HashSet<>();
        List<Entry> undone = new ArrayList<>();
        Set<Entry> arrived = Collections.newSetFromMap(new IdentityHashMap<>());
        int skipped = 0;
        for (int n = entries.size() - 1; n >= 0; n--) {
            Entry e = entries.get(n);
            read(e, now);
            boolean known = keys(e).stream().noneMatch(changedSince::contains);
            if (known) {
                undone.addAll(lateWrites(entries, n, now, back, arrived, changedSince));
            }
            List<Integer> current = values(e, back, now);
            if (known && !e.sure() && !current.equals(e.sent()) && current.equals(e.before())) {
                // The device did not do this write.
                continue;
            }
            if (!known || !current.equals(e.sent())) {
                context.diagnostic("warning: " + e.table().label() + ":" + e.address() + " of unit " + e.unit()
                        + " changed since (now " + values(e, now, now) + ", sent " + e.sent() + "): left as it is");
                changedSince.addAll(keys(e));
                skipped++;
                continue;
            }
            for (int i = 0; i < e.sent().size(); i++) {
                back.put(key(e, i), e.before().get(i));
            }
            undone.add(e);
        }
        List<Change> plan = plan(undone, now, back);
        if (plan.isEmpty()) {
            context.note("nothing to write");
            return skipped == 0 ? ExitCode.SUCCESS.code() : ExitCode.PARTIAL.code();
        }
        Writes.checkFunctions(context, plan, false);
        List<Change> open = new ArrayList<>(plan);
        SafetyGate.Result result;
        try {
            result = gate.apply(plan, c -> {
                Writes.send(context, c, false);
                open.remove(c);
            });
        } catch (ModbusException e) {
            // The rest is not sent: a caller that follows the run learns which values are not back.
            context.progress("not-restored", Map.of("items", open.stream()
                    .map(c -> Changes.notRestored(c, e.getMessage())).toList()));
            throw e;
        }
        Changes.report(this, gate, result, plan);
        return skipped == 0 ? ExitCode.SUCCESS.code() : ExitCode.PARTIAL.code();
    }

    /**
     * The earlier writes without an answer that arrived after write {@code n}, if they explain why the device does not
     * hold what it sent. Then {@code back} gets the items that they replaced. A write arrives once.
     */
    private List<Entry> lateWrites(List<Entry> entries, int n, Map<String, Integer> now, Map<String, Integer> back,
            Set<Entry> arrived, Set<String> changedSince) {
        Entry e = entries.get(n);
        Map<String, Integer> replaced = new HashMap<>(back);
        List<Entry> late = new ArrayList<>();
        for (int k = n - 1; k >= 0 && !explained(e, values(e, replaced, now)); k--) {
            Entry o = entries.get(k);
            if (o.sure() || arrived.contains(o) || Collections.disjoint(keys(o), keys(e))
                    || !Collections.disjoint(changedSince, keys(o)) || done(entries, k)) {
                continue;
            }
            read(o, now);
            if (values(o, replaced, now).equals(o.sent())) {
                replaced.putAll(state(entries, k, n));
                late.add(o);
            }
        }
        if (late.isEmpty() || !explained(e, values(e, replaced, now))) {
            return List.of();
        }
        back.putAll(replaced);
        arrived.addAll(late);
        return late;
    }

    private static boolean explained(Entry e, List<Integer> current) {
        return current.equals(e.sent()) || !e.sure() && current.equals(e.before());
    }

    /** Whether the next write to the same items found that the device had done write {@code k}. */
    private static boolean done(List<Entry> entries, int k) {
        Entry o = entries.get(k);
        for (Entry next : entries.subList(k + 1, entries.size())) {
            for (int i = 0; next.read() && i < o.sent().size(); i++) {
                int found = keys(next).indexOf(key(o, i));
                if (found >= 0 && !o.sent().get(i).equals(o.before().get(i))) {
                    return next.before().get(found).equals(o.sent().get(i));
                }
            }
        }
        return false;
    }

    /** What the items of write {@code k} held after write {@code n}, if write {@code k} was not done yet. */
    private static Map<String, Integer> state(List<Entry> entries, int k, int n) {
        Map<String, Integer> state = new HashMap<>();
        Entry o = entries.get(k);
        for (int i = 0; i < o.sent().size(); i++) {
            state.put(key(o, i), o.before().get(i));
        }
        for (Entry next : entries.subList(k + 1, n + 1)) {
            for (int i = 0; i < next.sent().size(); i++) {
                state.replace(key(next, i), next.sent().get(i));
            }
        }
        return state;
    }

    /** Reads the items of a change that are not read yet. */
    private void read(Entry e, Map<String, Integer> now) {
        if (now.keySet().containsAll(keys(e))) {
            return;
        }
        int[] items = Reads.items(context.session().client(), new UnitId(e.unit()), e.table(), e.address(),
                e.sent().size());
        for (int i = 0; i < items.length; i++) {
            now.putIfAbsent(key(e, i), items[i]);
        }
    }

    /**
     * One write for each range that the session changed, straight to the items before the session: a value that the
     * session wrote in between never goes to the device again. A range inside another one needs no write of its own.
     */
    private static List<Change> plan(List<Entry> undone, Map<String, Integer> now, Map<String, Integer> back) {
        List<Entry> largestFirst = new ArrayList<>(undone);
        largestFirst.sort(Comparator.comparingInt((Entry e) -> e.sent().size()).reversed());
        Set<String> written = new HashSet<>();
        Set<Entry> kept = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Entry e : largestFirst) {
            if (!written.containsAll(keys(e)) && !values(e, now, now).equals(values(e, back, now))) {
                written.addAll(keys(e));
                kept.add(e);
            }
        }
        List<Change> plan = new ArrayList<>();
        for (Entry e : undone) {
            if (kept.contains(e)) {
                List<Integer> items = values(e, back, now);
                plan.add(new Change(e.unit(), "write", Optional.empty(), Optional.of(e.table()),
                        OptionalInt.of(e.address()), values(e, now, now), items, Optional.empty(), Map.of(),
                        "undo: write back " + items + " to " + e.table().label() + ":" + e.address()));
            }
        }
        return plan;
    }

    private static List<Integer> values(Entry e, Map<String, Integer> first, Map<String, Integer> otherwise) {
        return keys(e).stream().map(k -> first.containsKey(k) ? first.get(k) : otherwise.get(k)).toList();
    }

    private static List<String> keys(Entry e) {
        return IntStream.range(0, e.sent().size()).mapToObj(i -> key(e, i)).toList();
    }

    private static String key(Entry e, int i) {
        return e.unit() + " " + e.table() + " " + (e.address() + i);
    }

    private List<Entry> entries(String target) {
        List<Map<String, Object>> lines = Trail.read(context).stream()
                .filter(l -> target.equals(l.get("target")) && l.get("table") != null && l.get("before") != null
                        && l.get("sent") != null)
                // A refused write changed nothing.
                .filter(l -> !REFUSED.contains(String.valueOf(l.get("result"))))
                .filter(l -> session != null ? String.valueOf(l.get("session")).startsWith(session)
                        : !"undo".equals(l.get("command")))
                .toList();
        if (lines.isEmpty()) {
            throw new CliException(ExitCode.USAGE, "the audit trail has no change to undo at " + target
                    + (session != null ? " in that session" : ""));
        }
        Object chosen = lines.get(lines.size() - 1).get("session");
        List<Entry> entries = new ArrayList<>();
        for (Map<String, Object> l : lines) {
            if (chosen.equals(l.get("session"))) {
                Table table = References.table(String.valueOf(l.get("table"))).orElseThrow();
                entries.add(new Entry(number(l.get("unit")), table, number(l.get("address")), numbers(l.get("before")),
                        numbers(l.get("sent")), "ok".equals(l.get("result")),
                        !"checkout".equals(l.get("command"))));
            }
        }
        return entries;
    }

    private static int number(Object o) {
        return new BigDecimal(String.valueOf(o)).intValueExact();
    }

    private static List<Integer> numbers(Object o) {
        return ((List<?>) o).stream().map(UndoCommand::number).toList();
    }
}
