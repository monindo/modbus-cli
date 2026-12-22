package com.monindo.protocol.modbus.cli.command;

import com.monindo.protocol.modbus.ModbusException;
import com.monindo.protocol.modbus.UnitId;
import com.monindo.protocol.modbus.cli.CliException;
import com.monindo.protocol.modbus.cli.Context;
import com.monindo.protocol.modbus.cli.ExitCode;
import com.monindo.protocol.modbus.cli.config.Limits;
import com.monindo.protocol.modbus.cli.config.SecureFiles;
import com.monindo.protocol.modbus.cli.output.Html;
import com.monindo.protocol.modbus.cli.output.OutputFormat;
import com.monindo.protocol.modbus.cli.output.Table;
import com.monindo.protocol.modbus.cli.output.Text;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;

/** {@code survey}: the units behind one target, what they are and, on request, what they let a client read. */
@Command(name = "survey", description = "Find the units behind one target, read their identification and, with "
        + "--addresses, their readable addresses. It only reads.")
public final class SurveyCommand extends BaseCommand {

    @Option(names = "--units", paramLabel = "LIST", defaultValue = "1-247", description = "The unit ids. Default: "
            + "${DEFAULT-VALUE}.")
    private String units;

    @Option(names = "--addresses", description = "Also find the readable addresses of each unit, up to --to.")
    private boolean addresses;

    @Option(names = "--to", paramLabel = "ADDRESS", defaultValue = "999", description = "The last address of "
            + "--addresses. Default: ${DEFAULT-VALUE}.")
    private int to;

    @Option(names = "--report", paramLabel = "FILE", description = "Also write an HTML report to this file.")
    private String report;

    public SurveyCommand(Context context) {
        super(context, "survey");
    }

    @Override
    public Integer call() {
        OutputFormat format = format();
        if (to < 0 || to > 65_535) {
            throw new CliException(ExitCode.USAGE, "--to: 0 to 65535");
        }
        boolean serial = context.session().target().serialFrames();
        List<Integer> list = Ranges.parse(units, serial ? 1 : 0, 255, "--units");
        List<Map<String, Object>> found = new ArrayList<>();
        int[] requests = new int[2];
        for (Scans.Unit u : Scans.units(context, list, Limits.SCAN_PAUSE)) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("unit", u.unit());
            m.put("answer", u.answer());
            try {
                m.put("identification", Identity.read(context.session().client(), new UnitId(u.unit()))
                        .orElse(Map.of()));
            } catch (ModbusException e) {
                m.put("identification", Map.of());
                m.put("problem", "identification: " + e.getMessage());
            }
            if (addresses) {
                List<Object> ranges = new ArrayList<>();
                for (com.monindo.protocol.modbus.points.Table t : com.monindo.protocol.modbus.points.Table.values()) {
                    try {
                        for (Scans.Range r : Scans.addresses(context, new UnitId(u.unit()), t, 0, to,
                                Limits.SCAN_PAUSE, requests)) {
                            ranges.add(r.table().label() + ":" + r.from() + "-" + r.to());
                        }
                    } catch (ModbusException e) {
                        m.put("problem", t.label() + ": " + e.getMessage());
                    }
                }
                m.put("readable", ranges);
            }
            found.add(m);
        }
        String time = context.host().clock().instant().toString();
        Table table = new Table("UNIT", "ANSWER", "VENDOR", "PRODUCT", "REVISION", "READABLE", "PROBLEM");
        List<List<String>> rows = new ArrayList<>();
        for (Map<String, Object> m : found) {
            Map<?, ?> id = (Map<?, ?>) m.get("identification");
            List<String> row = List.of(String.valueOf(m.get("unit")), String.valueOf(m.get("answer")),
                    text(id.get("vendorName")), text(id.get("productCode")), text(id.get("revision")),
                    m.get("readable") instanceof List<?> r ? String.join(" ", r.stream().map(String::valueOf).toList())
                            : "", text(m.get("problem")));
            rows.add(row);
            table.row(row.toArray());
        }
        String summary = found.size() + " of " + list.size() + " units answered at "
                + context.session().target().describe();
        if (report != null) {
            Html html = new Html("Modbus survey").paragraph(time + ". " + summary + ".")
                    .table(List.of("Unit", "Answer", "Vendor", "Product", "Revision", "Readable", "Problem"), rows);
            if (requests[1] == 1) {
                html.paragraph("The address scan stopped at its limit of requests.");
            }
            try {
                SecureFiles.write(context.host().directory().resolve(report), html.render());
            } catch (IOException e) {
                throw new CliException(ExitCode.INTERNAL, Text.escape(report) + ": cannot be written: "
                        + SecureFiles.reason(e));
            }
        }
        if (format == OutputFormat.JSON) {
            Map<String, Object> doc = document();
            doc.put("time", time);
            doc.put("target", context.session().target().describe());
            doc.put("asked", list.size());
            doc.put("complete", requests[1] == 0);
            doc.put("units", found);
            json(doc);
        } else {
            context.print(table.render());
            context.note(summary);
        }
        return found.isEmpty() ? ExitCode.NO_ANSWER.code() : ExitCode.SUCCESS.code();
    }

    private static String text(Object o) {
        return o == null ? "" : Text.oneLine(o.toString());
    }
}
