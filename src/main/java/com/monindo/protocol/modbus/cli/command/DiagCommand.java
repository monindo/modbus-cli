package com.monindo.protocol.modbus.cli.command;

import com.monindo.protocol.modbus.DataBytes;
import com.monindo.protocol.modbus.UnitId;
import com.monindo.protocol.modbus.cli.CliException;
import com.monindo.protocol.modbus.cli.Context;
import com.monindo.protocol.modbus.cli.Session;
import com.monindo.protocol.modbus.cli.ExitCode;
import com.monindo.protocol.modbus.cli.output.OutputFormat;
import com.monindo.protocol.modbus.cli.output.Table;
import com.monindo.protocol.modbus.cli.safety.Change;
import com.monindo.protocol.modbus.cli.safety.SafetyGate;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.concurrent.Callable;
import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.Mixin;
import picocli.CommandLine.Option;
import picocli.CommandLine.Spec;

/** {@code diag}: the diagnostic functions of serial line devices (7, 8, 11, 12). */
@Command(name = "diag", synopsisSubcommandLabel = "COMMAND", description = "Diagnostic functions of serial line "
        + "devices. Many TCP devices do not have them.")
public final class DiagCommand implements Callable<Integer> {

    private static final String[] COUNTERS = {"busMessage", "busCommunicationError", "busExceptionError",
            "serverMessage", "serverNoResponse", "serverNak", "serverBusy", "busCharacterOverrun"};

    @Spec
    private CommandLine.Model.CommandSpec spec;

    @Mixin
    private HelpOption help;

    public DiagCommand(Context context) {
    }

    @Override
    public Integer call() {
        spec.commandLine().usage(spec.commandLine().getErr());
        return ExitCode.USAGE.code();
    }

    /** A diagnostic command: it prints names and values. */
    abstract static class Diag extends BaseCommand {

        Diag(Context context, String command) {
            super(context, command);
        }

        final UnitId unit() {
            return context.session().unit(OptionalInt.empty());
        }

        final int result(OutputFormat format, Map<String, Object> values) {
            if (format == OutputFormat.JSON) {
                Map<String, Object> doc = document();
                doc.put("unit", unit().value());
                doc.putAll(values);
                json(doc);
            } else {
                Table t = new Table("NAME", "VALUE");
                values.forEach(t::row);
                context.print(t.render());
            }
            return ExitCode.SUCCESS.code();
        }

        /** Sends a diagnostic sub-function with the data 0000, and gives the number in the answer. */
        final int number(int subFunction) {
            byte[] data = Session.await(context.session().client().diagnostics(unit(), subFunction,
                    DataBytes.of((byte) 0, (byte) 0))).toByteArray();
            return data.length < 2 ? 0 : (data[data.length - 2] & 0xFF) << 8 | data[data.length - 1] & 0xFF;
        }
    }

    /** {@code diag echo}. */
    @Command(name = "echo", description = "Send data and check that the device gives it back (function 8, sub-function "
            + "0).")
    public static final class Echo extends Diag {

        public Echo(Context context) {
            super(context, "diag echo");
        }

        @Override
        public Integer call() {
            OutputFormat format = format();
            DataBytes sent = DataBytes.of((byte) 0xA5, (byte) 0x37);
            boolean same = sent.equals(Session.await(context.session().client().diagnostics(unit(), 0, sent)));
            result(format, Map.of("echo", same));
            return same ? ExitCode.SUCCESS.code() : ExitCode.DEVICE_ERROR.code();
        }
    }

    /** {@code diag counters}. */
    @Command(name = "counters", description = "Read the diagnostic register and the counters of the line (function 8).")
    public static final class Counters extends Diag {

        public Counters(Context context) {
            super(context, "diag counters");
        }

        @Override
        public Integer call() {
            OutputFormat format = format();
            Map<String, Object> values = new LinkedHashMap<>();
            values.put("diagnosticRegister", number(2));
            for (int i = 0; i < COUNTERS.length; i++) {
                values.put(COUNTERS[i], number(11 + i));
            }
            return result(format, values);
        }
    }

    /** {@code diag status}. */
    @Command(name = "status", description = "Read the exception status, the communication event counter and log "
            + "(functions 7, 11, 12).")
    public static final class Status extends Diag {

        public Status(Context context) {
            super(context, "diag status");
        }

        @Override
        public Integer call() {
            OutputFormat format = format();
            var client = context.session().client();
            Map<String, Object> values = new LinkedHashMap<>();
            values.put("exceptionStatus", Session.await(client.readExceptionStatus(unit())));
            var counter = Session.await(client.getCommEventCounter(unit()));
            values.put("status", counter.status());
            values.put("eventCount", counter.eventCount());
            var log = Session.await(client.getCommEventLog(unit()));
            values.put("messageCount", log.messageCount());
            values.put("events", HexFormat.of().formatHex(log.events().toByteArray()));
            return result(format, values);
        }
    }

    /** {@code diag control}: the sub-functions that change the state of a device. */
    @Command(name = "control", description = "Change the state of a device (function 8): restart its communication, "
            + "make it listen only, or clear its counters. It goes through the safety checks of a write.")
    public static final class Control extends Diag {

        @Option(names = "--action", required = true, paramLabel = "ACTION", description = "restart, listen-only, "
                + "clear-counters or clear-overrun.")
        private String action;

        public Control(Context context) {
            super(context, "diag control");
        }

        @Override
        public Integer call() {
            format();
            SafetyGate gate = new SafetyGate(context, "diag control");
            gate.checkAllowed();
            int sub = switch (action) {
                case "restart" -> 1;
                case "listen-only" -> 4;
                case "clear-counters" -> 10;
                case "clear-overrun" -> 20;
                default -> throw new CliException(ExitCode.USAGE, "--action: restart, listen-only, clear-counters or "
                        + "clear-overrun");
            };
            List<Change> plan = List.of(Change.action(unit().value(), "diagnostics", Map.of("subFunction", sub),
                    "diagnostics " + action));
            SafetyGate.Result result = gate.apply(plan, c -> {
                try {
                    Session.await(context.session().client().diagnostics(unit(), sub,
                            DataBytes.of((byte) 0, (byte) 0)));
                } catch (com.monindo.protocol.modbus.ModbusTimeoutException e) {
                    // A device that listens only never answers, also not to this request.
                    if (sub != 4) {
                        throw e;
                    }
                }
            });
            Changes.report(this, gate, result, plan);
            return ExitCode.SUCCESS.code();
        }
    }
}
