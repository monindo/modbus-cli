package com.monindo.protocol.modbus.cli.command;

import com.monindo.protocol.modbus.cli.point.References;
import com.monindo.protocol.modbus.CoilValues;
import com.monindo.protocol.modbus.ModbusException;
import com.monindo.protocol.modbus.ModbusExceptionResponse;
import com.monindo.protocol.modbus.RegisterValues;
import com.monindo.protocol.modbus.UnitId;
import com.monindo.protocol.modbus.cli.Context;
import com.monindo.protocol.modbus.cli.Session;
import com.monindo.protocol.modbus.cli.point.Codec;
import com.monindo.protocol.modbus.points.Table;
import com.monindo.protocol.modbus.points.Point;
import com.monindo.protocol.modbus.client.ModbusClient;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Reads the items of points. Points of one unit and table that are close go in one request; when the device refuses a
 * merged request with an exception, each point is read alone, so that one bad address does not hide the others.
 */
final class Reads {

    private Reads() {
    }

    /**
     * The result of one point.
     *
     * @param point the point
     * @param unit the unit that was asked
     * @param raw the items: registers, or bits as 0 and 1; empty after a failure
     * @param value the decoded value; {@code null} after a failure
     * @param failure why the read failed
     */
    record Value(Point point, int unit, List<Integer> raw, Object value, Optional<ModbusException> failure) {
    }

    /** The items of a range of a table: registers, or bits as 0 and 1. */
    static int[] items(ModbusClient client, UnitId unit, Table table, int address, int quantity) {
        return switch (table) {
            case COIL -> bits(Session.await(client.readCoils(unit, address, quantity)));
            case DISCRETE_INPUT -> bits(Session.await(client.readDiscreteInputs(unit, address, quantity)));
            case INPUT_REGISTER -> Session.await(client.readInputRegisters(unit, address, quantity)).toArray();
            case HOLDING_REGISTER -> Session.await(client.readHoldingRegisters(unit, address, quantity)).toArray();
        };
    }

    private static int[] bits(CoilValues values) {
        int[] out = new int[values.size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = values.get(i) ? 1 : 0;
        }
        return out;
    }

    /** Reads points, in the order given. A gap of {@code maxGap} items between two points is read and ignored. */
    static List<Value> read(Context context, List<Point> points, int maxGap) {
        Session session = context.session();
        record Key(int unit, Table table) {
        }
        Map<Key, List<Integer>> groups = new LinkedHashMap<>();
        for (int i = 0; i < points.size(); i++) {
            Point p = points.get(i);
            groups.computeIfAbsent(new Key(session.unit(References.unit(p)).value(), p.table()), k -> new ArrayList<>()).add(i);
        }
        Value[] out = new Value[points.size()];
        ModbusClient client = session.client();
        groups.forEach((key, indexes) -> {
            indexes.sort(Comparator.comparingInt(i -> points.get(i).address()));
            int from = 0;
            while (from < indexes.size()) {
                int start = points.get(indexes.get(from)).address();
                int end = start + points.get(indexes.get(from)).length();
                int to = from + 1;
                while (to < indexes.size()) {
                    Point next = points.get(indexes.get(to));
                    int nextEnd = Math.max(end, next.address() + next.length());
                    if (next.address() > end + maxGap || nextEnd - start > key.table().maxRead()) {
                        break;
                    }
                    end = nextEnd;
                    to++;
                }
                block(context, client, key.unit(), points, indexes.subList(from, to), start, end, out);
                from = to;
            }
        });
        return Arrays.asList(out);
    }

    private static void block(Context context, ModbusClient client, int unit, List<Point> points,
            List<Integer> indexes, int start, int end, Value[] out) {
        Point first = points.get(indexes.get(0));
        try {
            context.trace("read unit " + unit + " " + first.table().label() + ":" + start + " count " + (end - start));
            int[] items = items(client, new UnitId(unit), first.table(), start, end - start);
            for (int i : indexes) {
                Point p = points.get(i);
                out[i] = value(p, unit, Arrays.copyOfRange(items, p.address() - start,
                        p.address() - start + p.length()));
            }
        } catch (ModbusExceptionResponse e) {
            if (indexes.size() > 1) {
                for (int i : indexes) {
                    Point p = points.get(i);
                    block(context, client, unit, points, List.of(i), p.address(), p.address() + p.length(), out);
                }
                return;
            }
            out[indexes.get(0)] = new Value(first, unit, List.of(), null, Optional.of(e));
        } catch (ModbusException e) {
            for (int i : indexes) {
                out[i] = new Value(points.get(i), unit, List.of(), null, Optional.of(e));
            }
        }
    }

    /** The value of a point from its items. */
    static Value value(Point p, int unit, int[] items) {
        Object value = p.table().bits() ? Boolean.valueOf(items[0] != 0)
                : Codec.decode(p, RegisterValues.of(items));
        return new Value(p, unit, Arrays.stream(items).boxed().toList(), value, Optional.empty());
    }
}
