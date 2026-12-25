package com.monindo.protocol.modbus.cli.command;

import com.monindo.protocol.modbus.cli.CliException;
import com.monindo.protocol.modbus.cli.Context;
import com.monindo.protocol.modbus.cli.ExitCode;
import com.monindo.protocol.modbus.cli.config.SecureFiles;
import com.monindo.protocol.modbus.cli.json.Json;
import com.monindo.protocol.modbus.cli.output.OutputFormat;
import com.monindo.protocol.modbus.cli.output.Table;
import com.monindo.protocol.modbus.cli.output.Text;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;

/** {@code snapshot}: the items of the point map or of ranges, as JSON. */
@Command(name = "snapshot", description = "Read the points of the map, or ranges of addresses, into a snapshot for "
        + "diff, restore and sim --from. It only reads.")
public final class SnapshotCommand extends BaseCommand {

    @Option(names = "--range", paramLabel = "TABLE:FIRST-LAST", description = "Addresses to read, such as hr:0-99. "
            + "Without it: the points of the map.")
    private List<String> ranges = new ArrayList<>();

    @Option(names = {"--file", "--to"}, paramLabel = "FILE", description = "Write the snapshot to this file. --to "
            + "is the earlier name.")
    private String to;

    public SnapshotCommand(Context context) {
        super(context, "snapshot");
    }

    @Override
    public String schema() {
        return Snapshots.SCHEMA;
    }

    @Override
    public Integer call() {
        OutputFormat format = format();
        var points = ranges.isEmpty() ? Points.map(context) : List.<com.monindo.protocol.modbus.points.Point>of();
        List<Snapshots.Range> wanted = ranges.isEmpty() ? Snapshots.ranges(context, points)
                : ranges.stream().map(r -> Snapshots.range(context, r)).toList();
        if (wanted.isEmpty()) {
            throw new CliException(ExitCode.USAGE, "give --range, or a site profile with a point map");
        }
        Snapshots.Snapshot snapshot = Snapshots.take(context, wanted, points);
        Map<String, Object> doc = Snapshots.json(snapshot, context.host().clock().instant().toString());
        int items = snapshot.items().size();
        if (to != null) {
            try {
                SecureFiles.write(context.host().directory().resolve(to), Json.write(doc, true) + "\n");
            } catch (IOException e) {
                throw new CliException(ExitCode.INTERNAL, Text.escape(to) + ": cannot be written: "
                        + SecureFiles.reason(e));
            }
            context.note(items + " items written to " + to);
        } else if (format == OutputFormat.JSON) {
            json(doc);
        } else {
            Table t = new Table("UNIT", "ADDRESS", "ITEM");
            snapshot.items().forEach((i, v) -> t.row(i.unit(), i.reference(), v));
            context.print(t.render());
        }
        snapshot.errors().forEach(e -> context.diagnostic("error: unit " + e.get("unit") + " " + e.get("table") + ":"
                + e.get("address") + " count " + e.get("count") + ": " + Text.oneLine(String.valueOf(e.get("error")))));
        if (snapshot.errors().isEmpty()) {
            return ExitCode.SUCCESS.code();
        }
        return items > 0 ? ExitCode.PARTIAL.code() : ExitCode.DEVICE_ERROR.code();
    }
}
