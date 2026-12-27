package com.monindo.protocol.modbus.cli.command;

import com.monindo.protocol.modbus.cli.point.References;
import com.monindo.protocol.modbus.CoilValues;
import com.monindo.protocol.modbus.ExceptionCode;
import com.monindo.protocol.modbus.ModbusException;
import com.monindo.protocol.modbus.RegisterValues;
import com.monindo.protocol.modbus.UnitId;
import com.monindo.protocol.modbus.cli.Context;
import com.monindo.protocol.modbus.cli.Session;
import com.monindo.protocol.modbus.cli.point.Codec;
import com.monindo.protocol.modbus.points.Table;
import com.monindo.protocol.modbus.points.Point;
import com.monindo.protocol.modbus.points.PointValue;
import com.monindo.protocol.modbus.client.ModbusClient;
import com.monindo.protocol.modbus.client.poll.ReadPlan;
import com.monindo.protocol.modbus.client.poll.ReadRequest;
import com.monindo.protocol.modbus.client.poll.Sample;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.IntStream;

/**
 * Reads the items of points. Points of one unit and table that are close go in one request; when the device refuses a
 * merged request with an exception, each point is read alone, so that one bad address does not hide the others.
 */
final class Reads {

    /** Any refusal of a merged request reads its points alone. */
    private static final ExceptionCode[] EVERY_CODE = IntStream.rangeClosed(1, 255).mapToObj(ExceptionCode::new)
            .toArray(ExceptionCode[]::new);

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
        return read(context, points, maxGap, new HashSet<>());
    }

    /** The same, and adds each request that gave a sample to {@code traced}. */
    static List<Value> read(Context context, List<Point> points, int maxGap, Set<ReadRequest> traced) {
        if (points.isEmpty()) {
            return List.of();
        }
        Session session = context.session();
        List<Point> named = points.stream().map(p -> Points.at(p, session.unit(References.unit(p)))).toList();
        // A person who asks for a point wants its own answer: each request is tried, also after a time-out.
        ReadPlan plan = ReadPlan.builder(named).maxGap(maxGap).stopWhenSilent(false).splitOn(EVERY_CODE).build();
        List<Sample> samples = Session.await(session.client().unit(named.get(0).unit().orElseThrow()).read(plan,
                sample -> sample.request().filter(traced::add).ifPresent(r -> context.trace("read unit "
                        + r.unit().value() + " " + sample.point().table().label() + ":" + r.address() + " count "
                        + r.quantity()))));
        List<Value> out = new ArrayList<>(points.size());
        for (int i = 0; i < samples.size(); i++) {
            out.add(value(points.get(i), samples.get(i)));
        }
        return out;
    }

    private static Value value(Point point, Sample sample) {
        int unit = sample.point().unit().orElseThrow().value();
        if (sample.failure().isPresent()) {
            return new Value(point, unit, List.of(), null, sample.failure());
        }
        int[] items = sample.registers().map(RegisterValues::toArray).orElseGet(
                () -> new int[] {sample.value().orElseThrow().equals(PointValue.of(true)) ? 1 : 0});
        return value(point, unit, items);
    }

    /** The value of a point from its items. */
    static Value value(Point p, int unit, int[] items) {
        Object value = p.table().bits() ? Boolean.valueOf(items[0] != 0)
                : Codec.decode(p, RegisterValues.of(items));
        return new Value(p, unit, Arrays.stream(items).boxed().toList(), value, Optional.empty());
    }
}
