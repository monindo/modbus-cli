package com.monindo.protocol.modbus.cli.command;

import com.monindo.protocol.modbus.ModbusException;
import com.monindo.protocol.modbus.ModbusExceptionResponse;
import com.monindo.protocol.modbus.UnitId;
import com.monindo.protocol.modbus.cli.CliException;
import com.monindo.protocol.modbus.cli.Context;
import com.monindo.protocol.modbus.cli.ExitCode;
import com.monindo.protocol.modbus.cli.output.OutputFormat;
import com.monindo.protocol.modbus.cli.output.Text;
import com.monindo.protocol.modbus.points.Table;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;

/** {@code modbus ping}: the time of a read. */
@Command(name = "ping", description = "Time a read of holding register 0. An exception response is also an answer: "
        + "the device is there.")
public final class PingCommand extends BaseCommand {

    @Option(names = "--count", paramLabel = "N", defaultValue = "4", description = "The number of requests, 1 to "
            + "1000. Default: ${DEFAULT-VALUE}.")
    private int count;

    /** Makes the command. */
    public PingCommand(Context context) {
        super(context, "ping");
    }

    @Override
    public Integer call() {
        OutputFormat format = format();
        if (count < 1 || count > 1000) {
            throw new CliException(ExitCode.USAGE, "--count must be 1 to 1000");
        }
        UnitId unit = context.session().unit(OptionalInt.empty());
        Loops loop = new Loops(context);
        List<Object> replies = new ArrayList<>();
        int answered = 0;
        ModbusException last = null;
        for (int i = 0; i < count; i++) {
            if (i > 0 && !loop.pause(Duration.ofMillis(200))) {
                break;
            }
            long started = System.nanoTime();
            String result = "ok";
            boolean answer = true;
            try {
                Reads.items(context.session().client(), unit, Table.HOLDING_REGISTER, 0, 1);
            } catch (ModbusExceptionResponse e) {
                result = "exception " + e.exceptionCode().value();
            } catch (ModbusException e) {
                result = Text.oneLine(e.getMessage());
                answer = false;
                last = e;
            }
            double millis = Math.round((System.nanoTime() - started) / 1e4) / 100.0;
            answered += answer ? 1 : 0;
            if (format == OutputFormat.TABLE) {
                context.println("unit " + unit.value() + ": " + result + (answer ? " in " + millis + " ms" : ""));
            } else {
                Map<String, Object> r = new LinkedHashMap<>();
                r.put("result", result);
                r.put("millis", answer ? millis : null);
                replies.add(r);
            }
        }
        if (format == OutputFormat.JSON) {
            Map<String, Object> doc = document();
            doc.put("unit", unit.value());
            doc.put("sent", count);
            doc.put("answered", answered);
            doc.put("replies", replies);
            json(doc);
        }
        if (answered == 0 && last != null) {
            return ExitCode.of(last).code();
        }
        return answered == count ? ExitCode.SUCCESS.code() : ExitCode.PARTIAL.code();
    }
}
