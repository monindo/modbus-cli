package com.monindo.protocol.modbus.cli.command;

import com.monindo.protocol.modbus.DataBytes;
import com.monindo.protocol.modbus.ModbusExceptionResponse;
import com.monindo.protocol.modbus.ModbusTimeoutException;
import com.monindo.protocol.modbus.UnitId;
import com.monindo.protocol.modbus.cli.Context;
import com.monindo.protocol.modbus.cli.ExitCode;
import com.monindo.protocol.modbus.cli.Session;
import com.monindo.protocol.modbus.cli.output.OutputFormat;
import com.monindo.protocol.modbus.cli.output.Table;
import com.monindo.protocol.modbus.client.ModbusClient;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import picocli.CommandLine.Command;

/** {@code modbus identify}: the identification of a device. */
@Command(name = "identify", description = "Ask a device who it is: the identification objects (function 43/14) and "
        + "the server ID (function 17, on a serial line). Many devices have neither.")
public final class IdentifyCommand extends BaseCommand {

    /** Makes the command. */
    public IdentifyCommand(Context context) {
        super(context, "identify");
    }

    @Override
    public Integer call() {
        OutputFormat format = format();
        UnitId unit = context.session().unit(OptionalInt.empty());
        ModbusClient client = context.session().client();
        // A device on a serial line can stay silent for a function that it does not have: try both.
        ModbusTimeoutException silent = null;
        Optional<Map<String, String>> identification = Optional.empty();
        try {
            identification = Identity.read(client, unit);
        } catch (ModbusTimeoutException e) {
            silent = e;
            context.note("note: no answer to the identification objects (function 43/14)");
        }
        Optional<DataBytes> server = Optional.empty();
        try {
            server = Optional.of(Session.await(client.reportServerId(unit)));
        } catch (ModbusExceptionResponse e) {
            context.trace("report server id: " + e.getMessage());
        } catch (ModbusTimeoutException e) {
            if (silent != null) {
                throw silent;
            }
            context.note("note: no answer to the server ID (function 17)");
        }
        if (format == OutputFormat.JSON) {
            Map<String, Object> doc = document();
            doc.put("unit", unit.value());
            doc.put("identification", identification.map(m -> (Object) new LinkedHashMap<String, Object>(m))
                    .orElse(null));
            doc.put("serverId", server.map(d -> HexFormat.of().formatHex(d.toByteArray())).orElse(null));
            json(doc);
        } else {
            Table t = new Table("ITEM", "VALUE");
            identification.ifPresent(m -> m.forEach(t::row));
            server.ifPresent(d -> t.row("serverId", HexFormat.of().formatHex(d.toByteArray())));
            context.print(t.render());
        }
        if (identification.isEmpty() && server.isEmpty()) {
            context.note("note: unit " + unit.value() + " answers, and has no identification function");
        }
        return ExitCode.SUCCESS.code();
    }
}
