package com.monindo.protocol.modbus.cli.command;

import com.monindo.protocol.modbus.RegisterValues;
import com.monindo.protocol.modbus.cli.output.Text;
import com.monindo.protocol.modbus.points.Point;
import com.monindo.protocol.modbus.points.PointValue;
import com.monindo.protocol.modbus.points.Table;
import com.monindo.protocol.modbus.points.ValueType;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

/**
 * One place that {@code probe-write} changes and puts back: a point of the map, or a range whose items are independent
 * values.
 */
final class ProbeTarget {

    /**
     * One write to check.
     *
     * @param check the name of the check
     * @param function the function code
     * @param count the items that it writes, from the first one of the target
     * @param test the items to write
     */
    record Step(String check, int function, int count, int[] test) {
    }

    /** The most registers of a target: the most that function 23 writes. */
    static final int MAX_REGISTERS = 121;

    final String name;
    final Table table;
    final int address;
    final int count;
    private final Point point;
    /** The items before the run; empty until {@link #hold}. */
    private int[] before = {};
    private int[] test = {};

    private ProbeTarget(String name, Table table, int address, int count, Point point) {
        this.name = name;
        this.table = table;
        this.address = address;
        this.count = count;
        this.point = point;
    }

    static ProbeTarget of(Point p) {
        return new ProbeTarget(p.name(), p.table(), p.address(), p.length(), p);
    }

    static ProbeTarget of(Snapshots.Range r) {
        String items = r.table().label() + ":" + r.address() + (r.count() == 1 ? "" : "-" + (r.address() + r.count() - 1));
        return new ProbeTarget(items, r.table(), r.address(), r.count(), null);
    }

    boolean overlaps(ProbeTarget o) {
        return table == o.table && address < o.address + o.count && o.address < address + count;
    }

    /** The items, such as {@code hr:0} or {@code hr:0-3}. */
    String where() {
        return where(count);
    }

    /** The first items of the target, such as {@code hr:0}. */
    String where(int items) {
        return table.label() + ":" + address + (items == 1 ? "" : "-" + (address + items - 1));
    }

    /** Whether each item is a value of its own, which can be written alone. */
    boolean independent() {
        return point == null || count == 1;
    }

    String describe() {
        return name.equals(where()) ? where() : Text.escape(name) + " (" + where() + ")";
    }

    /**
     * Keeps the items before the run and chooses the items to write.
     *
     * @return why the target cannot be checked, or empty when it can
     */
    Optional<String> hold(int[] items) {
        before = items.clone();
        test = table.bits() ? Arrays.stream(items).map(i -> 1 - i).toArray()
                : point == null ? Arrays.stream(items).map(i -> i == 0xFFFF ? i - 1 : i + 1).toArray()
                : point(items);
        return test.length == 0 ? Optional.of("no other value of its type is close to the present one")
                : Optional.empty();
    }

    /** The point one raw step further, without its scale; empty if there is no such value. */
    private int[] point(int[] items) {
        Point raw = Point.holdingRegister("raw", address).type(point.type()).length(point.length())
                .wordOrder(point.wordOrder()).build();
        PointValue now = raw.decode(RegisterValues.of(items));
        List<PointValue> candidates = new ArrayList<>();
        if (now instanceof PointValue.Decimal d) {
            candidates.add(PointValue.of(d.value().add(BigDecimal.ONE)));
            candidates.add(PointValue.of(d.value().subtract(BigDecimal.ONE)));
        } else if (now instanceof PointValue.Text t && point.type() == ValueType.STRING) {
            String s = t.value();
            String start = s.isEmpty() ? "" : s.substring(0, s.length() - 1);
            candidates.add(PointValue.of(start + (s.endsWith("*") ? "+" : "*")));
        }
        for (PointValue v : candidates) {
            try {
                int[] out = raw.encode(v).toArray();
                if (!Arrays.equals(out, items)) {
                    return out;
                }
            } catch (IllegalArgumentException e) {
                // The type cannot hold it: the next candidate.
            }
        }
        return new int[0];
    }

    int[] before() {
        return before.clone();
    }

    int[] test() {
        return test.clone();
    }

    /**
     * The writes to check. One request writes a value of several registers: such a point is never written in parts. The
     * items of a range are independent, so its first item is also written alone.
     */
    List<Step> steps() {
        List<Step> steps = new ArrayList<>();
        int[] first = Arrays.copyOf(test, 1);
        if (table.bits()) {
            steps.add(new Step("write-single-coil", 5, 1, first));
            steps.add(new Step("write-multiple-coils-one", 15, 1, first));
            if (count > 1) {
                steps.add(new Step("write-multiple-coils", 15, count, test));
            }
            return steps;
        }
        if (point == null || count == 1) {
            steps.add(new Step("write-single-register", 6, 1, first));
            steps.add(new Step("write-multiple-registers-one", 16, 1, first));
        }
        if (count > 1) {
            steps.add(new Step("write-multiple-registers", 16, count, test));
        }
        if (point == null || count == 1) {
            steps.add(new Step("mask-write-register", 22, 1, new int[] {before[0] ^ 1}));
        }
        steps.add(new Step("read-write-registers", 23, count, test));
        return steps;
    }

    /** Whether the device holds the state before the run. */
    boolean original(int[] now) {
        return Arrays.equals(now, before);
    }

    /**
     * Whether the run knows the items: those before or those that it wrote. The items of a range are independent, so they
     * can be a mixture. A point of several registers is one value: a mixture is the value of another program.
     */
    boolean ours(int[] now) {
        if (point != null && count > 1) {
            return Arrays.equals(now, before) || Arrays.equals(now, test);
        }
        for (int i = 0; i < count; i++) {
            boolean masked = i == 0 && !table.bits() && now[0] == (before[0] ^ 1);
            if (now[i] != before[i] && now[i] != test[i] && !masked) {
                return false;
            }
        }
        return true;
    }
}
