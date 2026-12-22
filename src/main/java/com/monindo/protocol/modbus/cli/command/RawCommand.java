package com.monindo.protocol.modbus.cli.command;

import com.monindo.protocol.modbus.DataBytes;
import com.monindo.protocol.modbus.FunctionCode;
import com.monindo.protocol.modbus.UnitId;
import com.monindo.protocol.modbus.cli.CliException;
import com.monindo.protocol.modbus.cli.Context;
import com.monindo.protocol.modbus.cli.Session;
import com.monindo.protocol.modbus.cli.ExitCode;
import com.monindo.protocol.modbus.cli.output.OutputFormat;
import com.monindo.protocol.modbus.cli.safety.Change;
import com.monindo.protocol.modbus.cli.safety.SafetyGate;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.concurrent.atomic.AtomicReference;
import picocli.CommandLine.Command;
import picocli.CommandLine.Parameters;

/** {@code raw}: a request with a function code of the device maker. The CLI cannot know what it changes. */
@Command(name = "raw", description = "Send a request with a user-defined function code (65 to 72, 100 to 110). It "
        + "goes through the safety checks of a write.")
public final class RawCommand extends BaseCommand {

    @Parameters(index = "0", paramLabel = "FUNCTION", description = "The function code.")
    private int function;

    @Parameters(index = "1", arity = "0..1", paramLabel = "HEX", description = "The data after the function code, in "
            + "hexadecimal.")
    private String data = "";

    public RawCommand(Context context) {
        super(context, "raw");
    }

    @Override
    public Integer call() {
        OutputFormat format = format();
        SafetyGate gate = new SafetyGate(context, "raw");
        gate.checkAllowed();
        FunctionCode code;
        DataBytes bytes;
        try {
            code = new FunctionCode(function);
            if (!code.isUserDefined()) {
                throw new IllegalArgumentException("not a user-defined code: 65 to 72, or 100 to 110");
            }
            bytes = DataBytes.of(HexFormat.of().parseHex(data));
            if (bytes.length() > 252) {
                throw new IllegalArgumentException("at most 252 bytes of data");
            }
        } catch (IllegalArgumentException e) {
            throw new CliException(ExitCode.USAGE, e.getMessage());
        }
        UnitId unit = context.session().unit(OptionalInt.empty());
        List<Change> plan = List.of(Change.action(unit.value(), "custom",
                Map.of("function", function, "data", HexFormat.of().formatHex(bytes.toByteArray())),
                "send function " + function + " with " + bytes.length() + " bytes"));
        AtomicReference<String> answer = new AtomicReference<>();
        SafetyGate.Result result = gate.apply(plan, c -> answer.set(HexFormat.of().formatHex(
                Session.await(context.session().client().custom(unit, code, bytes)).toByteArray())));
        if (format == OutputFormat.JSON) {
            Map<String, Object> doc = document();
            doc.put("unit", unit.value());
            doc.put("function", function);
            doc.put("dryRun", result == SafetyGate.Result.DRY_RUN);
            doc.put("answer", answer.get());
            json(doc);
        } else {
            context.println(result == SafetyGate.Result.DRY_RUN ? "would " + gate.describe(plan.get(0))
                    : "answer: " + answer.get());
        }
        return ExitCode.SUCCESS.code();
    }
}
