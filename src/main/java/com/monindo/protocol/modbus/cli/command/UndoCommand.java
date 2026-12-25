package com.monindo.protocol.modbus.cli.command;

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

    /** One line of the trail that can be undone. */
    private record Entry(int unit, Table table, int address, List<Integer> before, List<Integer> sent) {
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
        int skipped = 0;
        for (int n = entries.size() - 1; n >= 0; n--) {
            Entry e = entries.get(n);
            read(e, now);
            List<Integer> current = values(e, back, now);
            if (!current.equals(e.sent()) || keys(e).stream().anyMatch(changedSince::contains)) {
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
        SafetyGate.Result result = gate.apply(plan, c -> Writes.send(context, c, false));
        Changes.report(this, gate, result, plan);
        return skipped == 0 ? ExitCode.SUCCESS.code() : ExitCode.PARTIAL.code();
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
                .filter(l -> "ok".equals(l.get("result")) || "timeout".equals(l.get("result")))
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
                        numbers(l.get("sent"))));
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
