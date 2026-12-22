package com.monindo.protocol.modbus.cli.command;

import com.monindo.protocol.modbus.cli.CliException;
import com.monindo.protocol.modbus.cli.Context;
import com.monindo.protocol.modbus.cli.ExitCode;
import com.monindo.protocol.modbus.cli.output.OutputFormat;
import com.monindo.protocol.modbus.cli.output.Table;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;

/** {@code diff}: the items that differ between two snapshots, or between a snapshot and the device now. */
@Command(name = "diff", description = "List the items that differ between two snapshots, or between a snapshot and "
        + "the device now (--live).")
public final class DiffCommand extends BaseCommand {

    @Parameters(index = "0", paramLabel = "SNAPSHOT", description = "The first snapshot.")
    private String first;

    @Parameters(index = "1", arity = "0..1", paramLabel = "SNAPSHOT", description = "The second snapshot.")
    private String second;

    @Option(names = "--live", description = "Compare with the items of the device now.")
    private boolean live;

    public DiffCommand(Context context) {
        super(context, "diff");
    }

    @Override
    public Integer call() {
        OutputFormat format = format();
        if (live == (second != null)) {
            throw new CliException(ExitCode.USAGE, "give a second snapshot or --live");
        }
        Snapshots.Snapshot a = Snapshots.load(context, first);
        Snapshots.Snapshot b = live ? Snapshots.take(context, a.blocks().stream()
                .map(x -> new Snapshots.Range(x.unit(), x.table(), x.address(), x.items().length)).toList(),
                a.points()) : Snapshots.load(context, second);
        Map<Snapshots.Item, Integer> before = a.items();
        Map<Snapshots.Item, Integer> after = b.items();
        TreeSet<Snapshots.Item> all = new TreeSet<>(before.keySet());
        all.addAll(after.keySet());
        List<Object> changes = new ArrayList<>();
        Table table = new Table("UNIT", "ADDRESS", "BEFORE", "AFTER");
        for (Snapshots.Item i : all) {
            Integer x = before.get(i);
            Integer y = after.get(i);
            if (x != null && x.equals(y)) {
                continue;
            }
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("unit", i.unit());
            m.put("table", i.table().label());
            m.put("address", i.address());
            m.put("before", x);
            m.put("after", y);
            changes.add(m);
            table.row(i.unit(), i.reference(), x == null ? "-" : x, y == null ? "-" : y);
        }
        if (format == OutputFormat.JSON) {
            Map<String, Object> doc = document();
            doc.put("same", changes.isEmpty());
            doc.put("changes", changes);
            json(doc);
        } else if (changes.isEmpty()) {
            context.println("no difference in " + all.size() + " items");
        } else {
            context.print(table.render());
        }
        return ExitCode.SUCCESS.code();
    }
}
