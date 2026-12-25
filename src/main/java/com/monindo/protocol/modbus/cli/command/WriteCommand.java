package com.monindo.protocol.modbus.cli.command;

import com.monindo.protocol.modbus.cli.Context;
import com.monindo.protocol.modbus.cli.ExitCode;
import com.monindo.protocol.modbus.points.Point;
import com.monindo.protocol.modbus.cli.safety.Change;
import com.monindo.protocol.modbus.cli.safety.SafetyGate;
import java.util.List;
import picocli.CommandLine.Command;
import picocli.CommandLine.Mixin;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;

/** {@code modbus write}: writes coils or holding registers, once, after confirmation. */
@Command(name = "write", description = "Write a value to a point: a name of the point map, or an address such as "
        + "hr:100. Several values fill consecutive items. The write is sent once.")
public final class WriteCommand extends BaseCommand {

    @Mixin
    private PointOptions options;

    @Option(names = "--multiple", description = "Use function 15 or 16 also for one item.")
    private boolean multiple;

    @Parameters(index = "0", paramLabel = "POINT", description = "A point name, or table:address.")
    private String point;

    @Parameters(index = "1..*", arity = "1..*", paramLabel = "VALUE", description = "on or off for a coil; else a "
            + "number or a text in the units of the point. Put -- before a negative number.")
    private List<String> values;

    /** Makes the command. */
    public WriteCommand(Context context) {
        super(context, "write");
    }

    @Override
    public Integer call() {
        format();
        SafetyGate gate = new SafetyGate(context, "write");
        gate.checkAllowed();
        Point p = Points.one(context, point, options);
        Writes.checkWritable(p);
        int[] items = Writes.encode(p, values);
        List<Change> plan = List.of(Writes.plan(context, p, items, values));
        Writes.checkFunctions(context, plan, multiple);
        SafetyGate.Result result = gate.apply(plan, c -> Writes.send(context, c, multiple));
        Changes.report(this, gate, result, plan);
        return ExitCode.SUCCESS.code();
    }
}
