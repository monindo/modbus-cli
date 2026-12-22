package com.monindo.protocol.modbus.cli.command;

import com.monindo.protocol.modbus.cli.point.References;
import com.monindo.protocol.modbus.CoilValues;
import com.monindo.protocol.modbus.RegisterValues;
import com.monindo.protocol.modbus.UnitId;
import com.monindo.protocol.modbus.cli.CliException;
import com.monindo.protocol.modbus.cli.Context;
import com.monindo.protocol.modbus.cli.ExitCode;
import com.monindo.protocol.modbus.cli.Session;
import com.monindo.protocol.modbus.cli.output.Text;
import com.monindo.protocol.modbus.cli.point.Codec;
import com.monindo.protocol.modbus.points.Point;
import com.monindo.protocol.modbus.cli.safety.Change;
import com.monindo.protocol.modbus.client.ModbusClient;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;

/** Plans and sends writes of items. */
final class Writes {

    private Writes() {
    }

    /**
     * The items of the values of a point; several values fill consecutive items.
     *
     * @throws CliException with {@link ExitCode#USAGE} for a value that the point cannot take
     */
    static int[] encode(Point point, List<String> values) {
        List<Integer> items = new ArrayList<>();
        for (String text : values) {
            try {
                if (point.table().bits()) {
                    items.add(Codec.bit(text) ? 1 : 0);
                } else {
                    for (int r : Codec.encode(point, text).toArray()) {
                        items.add(r);
                    }
                }
            } catch (IllegalArgumentException e) {
                throw new CliException(ExitCode.USAGE, Text.escape(point.name()) + ": " + Text.escape(text) + ": "
                        + e.getMessage());
            }
        }
        if (items.size() > References.maxWrite(point.table()) || point.address() + items.size() > 0x10000) {
            throw new CliException(ExitCode.USAGE, "one write holds at most " + References.maxWrite(point.table())
                    + " items, up to address 65535");
        }
        return items.stream().mapToInt(Integer::intValue).toArray();
    }

    /** Refuses a table that a client cannot write. */
    static void checkWritable(Point point) {
        if (!point.table().writable()) {
            throw new CliException(ExitCode.USAGE, References.of(point) + " cannot be written: only coils and holding "
                    + "registers can");
        }
    }

    /** The plan of one write: it reads the items before, except for a broadcast. */
    static Change plan(Context context, Point point, int[] items, List<String> values) {
        UnitId unit = context.session().unit(References.unit(point));
        List<Integer> before = List.of();
        boolean broadcast = unit.value() == 0 && context.session().target().serialFrames();
        if (!broadcast) {
            try {
                before = java.util.Arrays.stream(Reads.items(context.session().client(), unit, point.table(),
                        point.address(), items.length)).boxed().toList();
            } catch (com.monindo.protocol.modbus.ModbusExceptionResponse e) {
                context.note("note: the items before cannot be read (" + Text.oneLine(e.getMessage()) + "): undo "
                        + "cannot restore them");
            }
        }
        Optional<BigDecimal> number = Optional.empty();
        if (values.size() == 1 && !point.table().bits()) {
            try {
                number = Optional.of(new BigDecimal(values.get(0)));
            } catch (NumberFormatException e) {
                // a text value
            }
        } else if (values.size() == 1) {
            number = Optional.of(BigDecimal.valueOf(items[0]));
        }
        boolean named = !point.name().equals(References.of(point));
        return new Change(unit.value(), "write", named ? Optional.of(point.name()) : Optional.empty(),
                Optional.of(point.table()), OptionalInt.of(point.address()), before,
                java.util.Arrays.stream(items).boxed().toList(), number, Map.of(),
                "write " + Text.escape(String.join(" ", values)) + " to "
                        + (named ? Text.escape(point.name()) + " (" + References.of(point) + ")" : References.of(point)));
    }

    /**
     * Sends a write of items once.
     *
     * @param multiple use function 15 or 16 also for one item
     */
    static void send(ModbusClient client, Change change, boolean multiple) {
        UnitId unit = new UnitId(change.unit());
        int address = change.address().orElseThrow();
        List<Integer> items = change.after();
        if (change.table().orElseThrow().bits()) {
            if (items.size() == 1 && !multiple) {
                Session.await(client.writeSingleCoil(unit, address, items.get(0) != 0));
            } else {
                boolean[] bits = new boolean[items.size()];
                for (int i = 0; i < bits.length; i++) {
                    bits[i] = items.get(i) != 0;
                }
                Session.await(client.writeMultipleCoils(unit, address, CoilValues.of(bits)));
            }
        } else if (items.size() == 1 && !multiple) {
            Session.await(client.writeSingleRegister(unit, address, items.get(0)));
        } else {
            Session.await(client.writeMultipleRegisters(unit, address,
                    RegisterValues.of(items.stream().mapToInt(Integer::intValue).toArray())));
        }
    }
}
