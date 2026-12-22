package com.monindo.protocol.modbus.cli.command;

import com.monindo.protocol.modbus.ModbusException;
import com.monindo.protocol.modbus.ModbusExceptionResponse;
import com.monindo.protocol.modbus.ModbusTimeoutException;
import com.monindo.protocol.modbus.UnitId;
import com.monindo.protocol.modbus.cli.BuildInfo;
import com.monindo.protocol.modbus.cli.Context;
import com.monindo.protocol.modbus.cli.Session;
import com.monindo.protocol.modbus.cli.ExitCode;
import com.monindo.protocol.modbus.cli.config.Target;
import com.monindo.protocol.modbus.cli.json.Json;
import com.monindo.protocol.modbus.cli.output.OutputFormat;
import com.monindo.protocol.modbus.cli.output.Table;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.function.Supplier;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;

/** {@code probe}: what a device does with each read function, as {@code modbus-probe/1} for an issue report. */
@Command(name = "probe", description = "Check how one unit answers each read function, and give a report for an "
        + "issue. It only reads. No values and no network addresses without --include-values.")
public final class ProbeCommand extends BaseCommand {

    private static final String SCHEMA = "modbus-probe/1";

    @Option(names = "--include-values", description = "Put the items that the device answered into the report.")
    private boolean includeValues;

    public ProbeCommand(Context context) {
        super(context, "probe");
    }

    @Override
    public String schema() {
        return SCHEMA;
    }

    @Override
    public Integer call() {
        OutputFormat format = format();
        UnitId unit = context.session().unit(OptionalInt.empty());
        var client = context.session().client();
        List<Map<String, Object>> checks = new ArrayList<>();
        for (com.monindo.protocol.modbus.points.Table t : com.monindo.protocol.modbus.points.Table.values()) {
            int function = switch (t) {
                case COIL -> 1;
                case DISCRETE_INPUT -> 2;
                case HOLDING_REGISTER -> 3;
                case INPUT_REGISTER -> 4;
            };
            checks.add(check("read-" + t.label() + "-one", function, () -> Reads.items(client, unit, t, 0, 1)));
            checks.add(check("read-" + t.label() + "-maximum", function,
                    () -> Reads.items(client, unit, t, 0, t.maxRead())));
            checks.add(check("read-" + t.label() + "-last-address", function,
                    () -> Reads.items(client, unit, t, 0xFFFF, 1)));
        }
        checks.add(check("read-exception-status", 7, () -> Session.await(client.readExceptionStatus(unit))));
        checks.add(check("comm-event-counter", 11, () -> Session.await(client.getCommEventCounter(unit))));
        checks.add(check("report-server-id", 17, () -> Session.await(client.reportServerId(unit))));
        Map<String, String> identification = new LinkedHashMap<>();
        checks.add(check("device-identification", 43, () -> Identity.read(client, unit).map(m -> {
            identification.putAll(m);
            return m;
        })));
        checks.forEach(c -> {
            if (!includeValues) {
                c.remove("value");
            }
        });
        Map<String, Object> doc = document();
        Map<String, Object> tool = new LinkedHashMap<>();
        tool.put("name", "modbus-cli");
        tool.put("version", BuildInfo.load().cli());
        doc.put("tool", tool);
        doc.put("transport", transport(context.session().target()));
        doc.put("unit", unit.value());
        doc.put("identification", identification);
        doc.put("checks", checks);
        if (format == OutputFormat.JSON) {
            // One line: a person pastes it into an issue.
            context.println(Json.write(doc, false));
        } else {
            Table t = new Table("CHECK", "FUNCTION", "RESULT", "ms");
            checks.forEach(c -> t.row(c.get("id"), c.get("function"), c.get("result"), c.get("millis")));
            context.print(t.render());
        }
        return checks.stream().allMatch(c -> "timeout".equals(c.get("result"))) ? ExitCode.NO_ANSWER.code()
                : ExitCode.SUCCESS.code();
    }

    private Map<String, Object> check(String id, int function, Supplier<Object> request) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", id);
        m.put("function", function);
        long t0 = System.nanoTime();
        String result = "ok";
        Object value = null;
        try {
            Object answer = request.get();
            value = answer instanceof int[] items ? java.util.Arrays.stream(items).boxed().toList()
                    : String.valueOf(answer);
        } catch (ModbusExceptionResponse e) {
            result = "exception:" + e.exceptionCode().value();
        } catch (ModbusTimeoutException e) {
            result = "timeout";
        } catch (ModbusException e) {
            result = "error";
            context.trace(id + ": " + e.getMessage());
        }
        m.put("result", result);
        m.put("millis", (System.nanoTime() - t0) / 1_000_000);
        if (value != null) {
            m.put("value", value);
        }
        return m;
    }

    private static String transport(Target target) {
        return switch (target) {
            case Target.Tcp t -> t.tls() ? "tls" : "tcp";
            case Target.Serial s -> "serial-" + s.mode().name().toLowerCase(java.util.Locale.ROOT);
            case Target.Framed f -> f.mode().name().toLowerCase(java.util.Locale.ROOT) + (f.udp() ? "-udp" : "-tcp");
        };
    }
}
