package com.monindo.protocol.modbus.cli.command;

import com.monindo.protocol.modbus.cli.Context;
import com.monindo.protocol.modbus.cli.output.Csv;
import com.monindo.protocol.modbus.cli.output.OutputFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import picocli.CommandLine.Command;
import picocli.CommandLine.Mixin;
import picocli.CommandLine.Parameters;

/** {@code modbus read}: the values of points. */
@Command(name = "read", description = "Read points: names of the point map, or addresses such as hr:100 or 40101. "
        + "Without a point, read every point of the map.")
public final class ReadCommand extends BaseCommand {

    @Mixin
    private PointOptions options;

    @Parameters(arity = "0..*", paramLabel = "POINT", description = "A point name, or table:address.")
    private List<String> points = new ArrayList<>();

    /** Makes the command. */
    public ReadCommand(Context context) {
        super(context, "read");
    }

    @Override
    public List<OutputFormat> outputs() {
        return List.of(OutputFormat.TABLE, OutputFormat.JSON, OutputFormat.CSV);
    }

    @Override
    public Integer call() {
        OutputFormat format = format();
        List<Reads.Value> values = Reads.read(context, Points.of(context, points, options), 0);
        if (format == OutputFormat.TABLE) {
            context.print(Rows.table(values));
        } else if (format == OutputFormat.CSV) {
            StringBuilder sb = new StringBuilder(Csv.line(List.of("point", "unit", "table", "address", "value",
                    "measure", "error")));
            for (Reads.Value v : values) {
                sb.append(Csv.line(java.util.Arrays.asList(v.point().name(), v.unit(), v.point().table().label(),
                        v.point().address(), Rows.text(v.value()), v.point().measure().orElse(""),
                        v.failure().map(Throwable::getMessage).orElse(""))));
            }
            context.print(sb.toString());
        } else {
            Map<String, Object> doc = document();
            doc.put("values", values.stream().map(Rows::json).toList());
            json(doc);
        }
        return Rows.exit(values);
    }
}
