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
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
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
        // What the items hold after the changes of this plan, so that two changes of one item both go back.
        Map<String, Integer> planned = new HashMap<>();
        List<Change> plan = new ArrayList<>();
        int skipped = 0;
        for (int n = entries.size() - 1; n >= 0; n--) {
            Entry e = entries.get(n);
            int[] now = Reads.items(context.session().client(), new UnitId(e.unit()), e.table(), e.address(),
                    e.sent().size());
            List<Integer> current = new ArrayList<>();
            for (int i = 0; i < now.length; i++) {
                current.add(planned.getOrDefault(key(e, i), now[i]));
            }
            if (!current.equals(e.sent())) {
                context.diagnostic("warning: " + e.table().label() + ":" + e.address() + " of unit " + e.unit()
                        + " changed since (now " + current + ", sent " + e.sent() + "): left as it is");
                skipped++;
                continue;
            }
            for (int i = 0; i < now.length; i++) {
                planned.put(key(e, i), e.before().get(i));
            }
            plan.add(new Change(e.unit(), "write", Optional.empty(), Optional.of(e.table()),
                    OptionalInt.of(e.address()), current, e.before(), Optional.empty(), Map.of(),
                    "undo: write back " + e.before() + " to " + e.table().label() + ":" + e.address()));
        }
        if (plan.isEmpty()) {
            context.note("nothing to write");
            return skipped == 0 ? ExitCode.SUCCESS.code() : ExitCode.PARTIAL.code();
        }
        SafetyGate.Result result = gate.apply(plan, c -> Writes.send(context.session().client(), c, false));
        Changes.report(this, gate, result, plan);
        return skipped == 0 ? ExitCode.SUCCESS.code() : ExitCode.PARTIAL.code();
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
