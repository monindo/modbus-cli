package com.monindo.protocol.modbus.cli.command;

import com.monindo.protocol.modbus.ExceptionCode;
import com.monindo.protocol.modbus.ModbusExceptionResponse;
import com.monindo.protocol.modbus.UnitId;
import com.monindo.protocol.modbus.cli.CliException;
import com.monindo.protocol.modbus.cli.Context;
import com.monindo.protocol.modbus.cli.ExitCode;
import com.monindo.protocol.modbus.cli.config.Limits;
import com.monindo.protocol.modbus.cli.output.Csv;
import com.monindo.protocol.modbus.cli.output.OutputFormat;
import com.monindo.protocol.modbus.cli.output.Table;
import com.monindo.protocol.modbus.cli.output.Text;
import com.monindo.protocol.modbus.cli.point.References;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;

/** {@code modbus dump}: the raw items of a range of a table. */
@Command(name = "dump", description = "Read a range of one table and show the raw items. A block that the device "
        + "refuses is reported, and the others are read.")
public final class DumpCommand extends BaseCommand {

    @Parameters(index = "0", paramLabel = "TABLE", description = "coil, di, ir or hr.")
    private String table;

    @Option(names = "--from", paramLabel = "ADDRESS", defaultValue = "0", description = "The first address, "
            + "zero-based. Default: ${DEFAULT-VALUE}.")
    private int from;

    @Option(names = "--count", paramLabel = "N", defaultValue = "10", description = "The number of items, 1 to 65536. "
            + "Default: ${DEFAULT-VALUE}.")
    private int count;

    @Option(names = "--interpret", description = "Also show the registers as integers, floating point numbers and "
            + "text, in each word order, to find the right type. For hr and ir, at most 1000 registers.")
    private boolean interpret;

    /** Makes the command. */
    public DumpCommand(Context context) {
        super(context, "dump");
    }

    @Override
    public List<OutputFormat> outputs() {
        return List.of(OutputFormat.TABLE, OutputFormat.JSON, OutputFormat.CSV);
    }

    @Override
    public String schema() {
        return "modbus-cli/dump/2";
    }

    private static Map<String, Object> error(int[] block, String message) {
        Map<String, Object> error = new LinkedHashMap<>();
        error.put("address", block[0]);
        error.put("count", block[1]);
        error.put("error", message);
        return error;
    }

    /** Adds a block that failed; one that follows the last with the same message extends it. */
    private static void failed(List<Map<String, Object>> errors, int[] block, String message) {
        if (!errors.isEmpty()) {
            Map<String, Object> last = errors.get(errors.size() - 1);
            if ((int) last.get("address") + (int) last.get("count") == block[0] && message.equals(last.get("error"))) {
                last.put("count", (int) last.get("count") + block[1]);
                return;
            }
        }
        errors.add(error(block, message));
    }

    static com.monindo.protocol.modbus.points.Table table(String name) {
        return References.table(name).orElseThrow(() -> new CliException(ExitCode.USAGE,
                "'" + Text.escape(name) + "' is not a table: coil, di, ir or hr"));
    }

    private static Table interpreted(com.monindo.protocol.modbus.points.Table t, Map<Integer, Integer> items) {
        Table out = new Table("ADDRESS", "TYPE", "ORDER", "VALUE");
        for (Map<String, Object> at : Interpretations.of(items)) {
            for (Object o : (List<?>) at.get("values")) {
                Map<?, ?> v = (Map<?, ?>) o;
                out.row(t.label() + ":" + at.get("address"), v.get("type"), v.get("order"), Rows.text(v.get("value")));
            }
        }
        return out;
    }

    @Override
    public Integer call() {
        OutputFormat format = format();
        com.monindo.protocol.modbus.points.Table t = table(table);
        if (from < 0 || count < 1 || count > Limits.MAX_DUMP || (long) from + count > 0x10000) {
            throw new CliException(ExitCode.USAGE, "--from and --count: a range of 1 to 65536 items up to address "
                    + "65535");
        }
        if (interpret && (t.bits() || count > Interpretations.MAX || format == OutputFormat.CSV)) {
            throw new CliException(ExitCode.USAGE, "--interpret is for hr and ir, at most " + Interpretations.MAX
                    + " registers, with the output table or json");
        }
        UnitId unit = context.session().unit(OptionalInt.empty());
        Map<Integer, Integer> items = new LinkedHashMap<>();
        List<Map<String, Object>> errors = new ArrayList<>();
        Deque<int[]> blocks = new ArrayDeque<>();
        for (int start = from; start < from + count; start += t.maxRead()) {
            blocks.add(new int[] {start, Math.min(t.maxRead(), from + count - start)});
        }
        Loops loop = new Loops(context);
        int requests = 0;
        while (!blocks.isEmpty()) {
            if (requests++ >= Limits.MAX_SCAN_REQUESTS) {
                context.note("warning: stopped after " + Limits.MAX_SCAN_REQUESTS + " requests. Give a smaller range.");
                errors.add(error(blocks.peek(), "not read: too many requests"));
                break;
            }
            int[] block = blocks.poll();
            context.progress("scan", Map.of("done", block[0] - from, "total", count, "at", t.label() + ":" + block[0]));
            try {
                int[] read = Reads.items(context.session().client(), unit, t, block[0], block[1]);
                for (int i = 0; i < read.length; i++) {
                    items.put(block[0] + i, read[i]);
                }
            } catch (ModbusExceptionResponse e) {
                // A block that holds an address that does not exist is cut in two, to read the rest of it.
                if (block[1] > 1 && e.exceptionCode().equals(ExceptionCode.ILLEGAL_DATA_ADDRESS)
                        && loop.pause(Duration.ofMillis(5))) {
                    int half = block[1] / 2;
                    blocks.addFirst(new int[] {block[0] + half, block[1] - half});
                    blocks.addFirst(new int[] {block[0], half});
                } else {
                    failed(errors, block, e.getMessage());
                }
            }
        }
        errors.forEach(e -> context.note("note: " + t.label() + ":" + e.get("address") + " count " + e.get("count")
                + ": " + Text.oneLine(String.valueOf(e.get("error")))));
        if (format == OutputFormat.TABLE) {
            Table out = new Table("ADDRESS", "VALUE", "HEX");
            items.forEach((a, v) -> out.row(t.label() + ":" + a, v, t.bits() ? "" : String.format("0x%04X", v)));
            context.print(out.render());
            if (interpret) {
                context.print(interpreted(t, items).render());
            }
        } else if (format == OutputFormat.CSV) {
            StringBuilder sb = new StringBuilder(Csv.line(List.of("table", "address", "value")));
            items.forEach((a, v) -> sb.append(Csv.line(List.of(t.label(), a, v))));
            context.print(sb.toString());
        } else {
            Map<String, Object> doc = document();
            doc.put("unit", unit.value());
            doc.put("table", t.label());
            List<Object> rows = new ArrayList<>();
            items.forEach((a, v) -> rows.add(List.of(a, v)));
            doc.put("items", rows);
            doc.put("errors", errors);
            if (interpret) {
                doc.put("interpreted", Interpretations.of(items));
            }
            json(doc);
        }
        if (errors.isEmpty()) {
            return ExitCode.SUCCESS.code();
        }
        return items.isEmpty() ? ExitCode.DEVICE_ERROR.code() : ExitCode.PARTIAL.code();
    }
}
