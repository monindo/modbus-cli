package com.monindo.protocol.modbus.cli.command;

import com.monindo.protocol.modbus.FileRecord;
import com.monindo.protocol.modbus.FileReference;
import com.monindo.protocol.modbus.RegisterValues;
import com.monindo.protocol.modbus.UnitId;
import com.monindo.protocol.modbus.cli.CliException;
import com.monindo.protocol.modbus.cli.Context;
import com.monindo.protocol.modbus.cli.Session;
import com.monindo.protocol.modbus.cli.ExitCode;
import com.monindo.protocol.modbus.cli.output.OutputFormat;
import com.monindo.protocol.modbus.cli.output.Table;
import com.monindo.protocol.modbus.cli.safety.Change;
import com.monindo.protocol.modbus.cli.safety.SafetyGate;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.concurrent.Callable;
import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.Mixin;
import picocli.CommandLine.Parameters;
import picocli.CommandLine.Spec;

/** {@code file}: file records (functions 20 and 21). */
@Command(name = "file", synopsisSubcommandLabel = "COMMAND", description = "Read and write file records (functions "
        + "20 and 21).")
public final class FileCommand implements Callable<Integer> {

    @Spec
    private CommandLine.Model.CommandSpec spec;

    @Mixin
    private HelpOption help;

    public FileCommand(Context context) {
    }

    @Override
    public Integer call() {
        spec.commandLine().usage(spec.commandLine().getErr());
        return ExitCode.USAGE.code();
    }

    private static List<Integer> read(Context context, UnitId unit, int file, int record, int length) {
        var answer = Session.await(context.session().client().readFileRecord(unit,
                List.of(new FileReference(file, record, length))));
        return java.util.Arrays.stream(answer.get(0).toArray()).boxed().toList();
    }

    private static CliException usage(IllegalArgumentException e) {
        return new CliException(ExitCode.USAGE, e.getMessage());
    }

    /** {@code file get}. */
    @Command(name = "get", description = "Read registers of a file.")
    public static final class Get extends BaseCommand {

        @Parameters(index = "0", paramLabel = "FILE", description = "The file number, 1 to 65535.")
        private int file;

        @Parameters(index = "1", paramLabel = "RECORD", description = "The first record, 0 to 9999.")
        private int record;

        @Parameters(index = "2", paramLabel = "LENGTH", description = "The number of registers, at most 124.")
        private int length;

        public Get(Context context) {
            super(context, "file get");
        }

        @Override
        public Integer call() {
            OutputFormat format = format();
            UnitId unit = context.session().unit(OptionalInt.empty());
            List<Integer> items;
            try {
                items = read(context, unit, file, record, length);
            } catch (IllegalArgumentException e) {
                throw usage(e);
            }
            if (format == OutputFormat.JSON) {
                Map<String, Object> doc = document();
                doc.put("unit", unit.value());
                doc.put("file", file);
                doc.put("record", record);
                doc.put("items", items);
                json(doc);
            } else {
                Table t = new Table("RECORD", "ITEM");
                for (int i = 0; i < items.size(); i++) {
                    t.row(record + i, items.get(i));
                }
                context.print(t.render());
            }
            return ExitCode.SUCCESS.code();
        }
    }

    /** {@code file put}. */
    @Command(name = "put", description = "Write registers of a file. It goes through the safety checks of a write.")
    public static final class Put extends BaseCommand {

        @Parameters(index = "0", paramLabel = "FILE", description = "The file number, 1 to 65535.")
        private int file;

        @Parameters(index = "1", paramLabel = "RECORD", description = "The first record, 0 to 9999.")
        private int record;

        @Parameters(index = "2..*", arity = "1..122", paramLabel = "VALUE", description = "The registers, 0 to 65535.")
        private List<Integer> values;

        public Put(Context context) {
            super(context, "file put");
        }

        @Override
        public Integer call() {
            format();
            SafetyGate gate = new SafetyGate(context, "file put");
            gate.checkAllowed();
            UnitId unit = context.session().unit(OptionalInt.empty());
            FileRecord wanted;
            try {
                wanted = new FileRecord(file, record,
                        RegisterValues.of(values.stream().mapToInt(Integer::intValue).toArray()));
            } catch (IllegalArgumentException e) {
                throw usage(e);
            }
            List<Integer> before = List.of();
            try {
                before = read(context, unit, file, record, values.size());
            } catch (com.monindo.protocol.modbus.ModbusExceptionResponse e) {
                context.note("note: the records before cannot be read");
            }
            List<Change> plan = List.of(new Change(unit.value(), "write-file", java.util.Optional.empty(),
                    java.util.Optional.empty(), OptionalInt.empty(), before, values, java.util.Optional.empty(),
                    Map.of("file", file, "record", record), "write " + values.size() + " registers to file " + file
                            + " record " + record));
            SafetyGate.Result result = gate.apply(plan, c -> Session.await(context.session().client()
                    .writeFileRecord(unit, List.of(wanted))));
            Changes.report(this, gate, result, plan);
            return ExitCode.SUCCESS.code();
        }
    }
}
