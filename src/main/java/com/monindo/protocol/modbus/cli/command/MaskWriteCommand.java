package com.monindo.protocol.modbus.cli.command;

import com.monindo.protocol.modbus.cli.point.References;
import com.monindo.protocol.modbus.UnitId;
import com.monindo.protocol.modbus.cli.CliException;
import com.monindo.protocol.modbus.cli.Context;
import com.monindo.protocol.modbus.cli.ExitCode;
import com.monindo.protocol.modbus.cli.Session;
import com.monindo.protocol.modbus.points.Table;
import com.monindo.protocol.modbus.points.Point;
import com.monindo.protocol.modbus.cli.safety.Change;
import com.monindo.protocol.modbus.cli.safety.SafetyGate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;

/** {@code modbus mask-write}: changes bits of one holding register with function 22. */
@Command(name = "mask-write", description = "Change bits of one holding register (function 22): new = (old AND "
        + "and-mask) OR (or-mask AND NOT and-mask). Or give --set and --clear.")
public final class MaskWriteCommand extends BaseCommand {

    @Option(names = "--and", paramLabel = "MASK", description = "The bits to keep, such as 0xFF00.")
    private String and;

    @Option(names = "--or", paramLabel = "MASK", description = "The bits to set where the AND mask is 0.")
    private String or;

    @Option(names = "--set", paramLabel = "BIT", split = ",", description = "Bits to set, 0 to 15.")
    private List<Integer> set = List.of();

    @Option(names = "--clear", paramLabel = "BIT", split = ",", description = "Bits to clear, 0 to 15.")
    private List<Integer> clear = List.of();

    @Parameters(index = "0", paramLabel = "POINT", description = "A holding register: a name, or hr:N.")
    private String point;

    /** Makes the command. */
    public MaskWriteCommand(Context context) {
        super(context, "mask-write");
    }

    @Override
    public Integer call() {
        format();
        SafetyGate gate = new SafetyGate(context, "mask-write");
        gate.checkAllowed();
        Point p = Points.one(context, point, new PointOptions());
        if (p.table() != Table.HOLDING_REGISTER || p.length() != 1) {
            throw new CliException(ExitCode.USAGE, "mask-write changes one holding register");
        }
        int andMask;
        int orMask;
        if (and != null || or != null) {
            if (!set.isEmpty() || !clear.isEmpty()) {
                throw new CliException(ExitCode.USAGE, "give --and and --or, or --set and --clear");
            }
            andMask = mask(and, 0xFFFF, "--and");
            orMask = mask(or, 0, "--or");
        } else {
            if (set.isEmpty() && clear.isEmpty()) {
                throw new CliException(ExitCode.USAGE, "give --and and --or, or --set and --clear");
            }
            andMask = 0xFFFF;
            orMask = 0;
            for (int bit : set) {
                andMask &= ~(1 << bit(bit));
                orMask |= 1 << bit;
            }
            for (int bit : clear) {
                if (set.contains(bit)) {
                    throw new CliException(ExitCode.USAGE, "bit " + bit + " is in --set and in --clear");
                }
                andMask &= ~(1 << bit(bit));
            }
        }
        UnitId unit = context.session().unit(References.unit(p));
        List<Integer> before = List.of();
        List<Integer> after = List.of();
        if (unit.value() != 0 || !context.session().target().serialFrames()) {
            int old = Reads.items(context.session().client(), unit, p.table(), p.address(), 1)[0];
            before = List.of(old);
            after = List.of((old & andMask | orMask & ~andMask) & 0xFFFF);
        }
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("andMask", andMask);
        fields.put("orMask", orMask);
        Change change = new Change(unit.value(), "mask-write", Optional.empty(), Optional.of(p.table()),
                OptionalInt.of(p.address()), before, after, Optional.empty(), fields,
                String.format("mask-write and=0x%04X or=0x%04X to %s", andMask, orMask, References.of(p)));
        int a = andMask;
        int o = orMask;
        SafetyGate.Result result = gate.apply(List.of(change), c -> Session.await(
                context.session().client().maskWriteRegister(unit, p.address(), a, o)));
        Changes.report(this, gate, result, List.of(change));
        return ExitCode.SUCCESS.code();
    }

    private static int bit(int bit) {
        if (bit < 0 || bit > 15) {
            throw new CliException(ExitCode.USAGE, "a bit is 0 to 15");
        }
        return bit;
    }

    private static int mask(String text, int fallback, String option) {
        if (text == null) {
            return fallback;
        }
        try {
            int n = Integer.decode(text);
            if (n >= 0 && n <= 0xFFFF) {
                return n;
            }
        } catch (NumberFormatException e) {
            // reported below
        }
        throw new CliException(ExitCode.USAGE, option + " is a number from 0 to 0xFFFF");
    }
}
