package com.monindo.protocol.modbus.cli.command;

import com.monindo.protocol.modbus.UnitId;
import com.monindo.protocol.modbus.cli.CliException;
import com.monindo.protocol.modbus.cli.Context;
import com.monindo.protocol.modbus.cli.Session;
import com.monindo.protocol.modbus.cli.ExitCode;
import com.monindo.protocol.modbus.cli.output.OutputFormat;
import com.monindo.protocol.modbus.cli.output.Table;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import picocli.CommandLine.Command;
import picocli.CommandLine.Parameters;

/** {@code fifo}: a FIFO queue (function 24). */
@Command(name = "fifo", description = "Read the FIFO queue at a holding register address (function 24).")
public final class FifoCommand extends BaseCommand {

    @Parameters(paramLabel = "ADDRESS", description = "The address of the queue, 0 to 65535.")
    private int address;

    public FifoCommand(Context context) {
        super(context, "fifo");
    }

    @Override
    public Integer call() {
        OutputFormat format = format();
        if (address < 0 || address > 0xFFFF) {
            throw new CliException(ExitCode.USAGE, "the address is 0 to 65535");
        }
        UnitId unit = context.session().unit(OptionalInt.empty());
        List<Integer> items = java.util.Arrays.stream(Session.await(context.session().client()
                .readFifoQueue(unit, address)).toArray()).boxed().toList();
        if (format == OutputFormat.JSON) {
            Map<String, Object> doc = document();
            doc.put("unit", unit.value());
            doc.put("address", address);
            doc.put("items", items);
            json(doc);
        } else {
            Table t = new Table("POSITION", "ITEM");
            for (int i = 0; i < items.size(); i++) {
                t.row(i, items.get(i));
            }
            context.print(t.render());
        }
        return ExitCode.SUCCESS.code();
    }
}
