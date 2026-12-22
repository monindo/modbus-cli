package com.monindo.protocol.modbus.cli.command;

import com.monindo.protocol.modbus.cli.point.References;
import com.monindo.protocol.modbus.cli.Context;
import com.monindo.protocol.modbus.cli.ExitCode;
import com.monindo.protocol.modbus.cli.safety.Change;
import com.monindo.protocol.modbus.cli.safety.SafetyGate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import picocli.CommandLine.Command;
import picocli.CommandLine.Parameters;

/** {@code restore}: writes the coils and holding registers of a snapshot that differ from the device. */
@Command(name = "restore", description = "Write back the coils and holding registers of a snapshot that differ from "
        + "the device. Inputs are not written.")
public final class RestoreCommand extends BaseCommand {

    @Parameters(paramLabel = "SNAPSHOT", description = "The snapshot file.")
    private String file;

    public RestoreCommand(Context context) {
        super(context, "restore");
    }

    @Override
    public Integer call() {
        format();
        SafetyGate gate = new SafetyGate(context, "restore");
        gate.checkAllowed();
        Snapshots.Snapshot wanted = Snapshots.load(context, file);
        List<Snapshots.Range> ranges = wanted.blocks().stream().filter(b -> b.table().writable())
                .map(b -> new Snapshots.Range(b.unit(), b.table(), b.address(), b.items().length)).toList();
        Map<Snapshots.Item, Integer> now = Snapshots.take(context, ranges, List.of()).items();
        List<Change> plan = plan(wanted.items(), now);
        if (plan.isEmpty()) {
            context.note("nothing differs: nothing to write");
            return ExitCode.SUCCESS.code();
        }
        SafetyGate.Result result = gate.apply(plan, c -> Writes.send(context.session().client(), c, false));
        Changes.report(this, gate, result, plan);
        return ExitCode.SUCCESS.code();
    }

    /** One change for each run of consecutive items that differ. */
    private static List<Change> plan(Map<Snapshots.Item, Integer> wanted, Map<Snapshots.Item, Integer> now) {
        List<Change> plan = new ArrayList<>();
        Snapshots.Item first = null;
        List<Integer> before = new ArrayList<>();
        List<Integer> after = new ArrayList<>();
        for (Map.Entry<Snapshots.Item, Integer> e : wanted.entrySet()) {
            Snapshots.Item i = e.getKey();
            Integer current = now.get(i);
            boolean differs = current != null && !current.equals(e.getValue());
            boolean next = first != null && i.unit() == first.unit() && i.table() == first.table()
                    && i.address() == first.address() + after.size() && after.size() < References.maxWrite(i.table());
            if (first != null && (!differs || !next)) {
                plan.add(change(first, before, after));
                first = null;
                before = new ArrayList<>();
                after = new ArrayList<>();
            }
            if (differs) {
                first = first == null ? i : first;
                before.add(current);
                after.add(e.getValue());
            }
        }
        if (first != null) {
            plan.add(change(first, before, after));
        }
        return plan;
    }

    private static Change change(Snapshots.Item first, List<Integer> before, List<Integer> after) {
        return new Change(first.unit(), "write", Optional.empty(), Optional.of(first.table()),
                OptionalInt.of(first.address()), before, after, Optional.empty(), Map.of(),
                "restore " + after.size() + " items from " + first.reference());
    }
}
