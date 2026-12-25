package com.monindo.protocol.modbus.cli.command;

import com.monindo.protocol.modbus.ModbusException;
import com.monindo.protocol.modbus.ModbusExceptionResponse;
import com.monindo.protocol.modbus.UnitId;
import com.monindo.protocol.modbus.cli.CliException;
import com.monindo.protocol.modbus.cli.Context;
import com.monindo.protocol.modbus.cli.ExitCode;
import com.monindo.protocol.modbus.cli.config.Limits;
import com.monindo.protocol.modbus.cli.config.SecureFiles;
import com.monindo.protocol.modbus.cli.json.JsonException;
import com.monindo.protocol.modbus.cli.json.JsonReader;
import com.monindo.protocol.modbus.cli.output.Text;
import com.monindo.protocol.modbus.points.Table;
import com.monindo.protocol.modbus.points.Point;
import com.monindo.protocol.modbus.cli.point.PointCsv;
import com.monindo.protocol.modbus.cli.point.References;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** A snapshot: the items of ranges of one or more units, at one time ({@code modbus-snapshot/1}). */
final class Snapshots {

    static final String SCHEMA = "modbus-snapshot/1";

    private Snapshots() {
    }

    /** A range of one table of one unit. */
    record Range(int unit, Table table, int address, int count) {
    }

    /** The items of a range. */
    record Block(int unit, Table table, int address, int[] items) {
    }

    /** A snapshot: the blocks that were read, and the ranges that could not be read. */
    record Snapshot(String target, List<Block> blocks, List<Map<String, Object>> errors, List<Point> points) {

        /** The items by unit, table and address. */
        Map<Item, Integer> items() {
            Map<Item, Integer> items = new TreeMap<>();
            for (Block b : blocks) {
                for (int i = 0; i < b.items().length; i++) {
                    items.put(new Item(b.unit(), b.table(), b.address() + i), b.items()[i]);
                }
            }
            return items;
        }
    }

    /** One coil, input or register. */
    record Item(int unit, Table table, int address) implements Comparable<Item> {

        @Override
        public int compareTo(Item o) {
            int c = Integer.compare(unit, o.unit);
            c = c != 0 ? c : table.compareTo(o.table);
            return c != 0 ? c : Integer.compare(address, o.address);
        }

        String reference() {
            return table.label() + ":" + address;
        }
    }

    /** A range in text: {@code hr:0-99} or {@code hr:100}. */
    static Range range(Context context, String text) {
        int dash = text.lastIndexOf('-');
        String first = dash < 0 ? text : text.substring(0, dash);
        var ref = References.parse(first);
        try {
            if (ref.isPresent()) {
                int to = dash < 0 ? ref.get().address() : Integer.parseInt(text.substring(dash + 1));
                int count = to - ref.get().address() + 1;
                if (count >= 1 && to <= 0xFFFF) {
                    return new Range(context.session().unit(java.util.OptionalInt.empty()).value(), ref.get().table(),
                            ref.get().address(), count);
                }
            }
        } catch (NumberFormatException e) {
            // reported below
        }
        throw new CliException(ExitCode.USAGE, "--range: table:first-last such as hr:0-99, but was '"
                + Text.escape(text) + "'");
    }

    /** The ranges of the points of a map, adjacent points merged. */
    static List<Range> ranges(Context context, List<Point> points) {
        Map<Item, Integer> items = new TreeMap<>();
        for (Point p : points) {
            int unit = context.session().unit(References.unit(p)).value();
            for (int i = 0; i < p.length(); i++) {
                items.put(new Item(unit, p.table(), p.address() + i), 0);
            }
        }
        List<Range> ranges = new ArrayList<>();
        for (Item i : items.keySet()) {
            Range last = ranges.isEmpty() ? null : ranges.get(ranges.size() - 1);
            if (last != null && last.unit() == i.unit() && last.table() == i.table()
                    && last.address() + last.count() == i.address()) {
                ranges.set(ranges.size() - 1, new Range(i.unit(), i.table(), last.address(), last.count() + 1));
            } else {
                ranges.add(new Range(i.unit(), i.table(), i.address(), 1));
            }
        }
        return ranges;
    }

    static Snapshot take(Context context, List<Range> ranges, List<Point> points) {
        long total = ranges.stream().mapToLong(Range::count).sum();
        if (total > Limits.MAX_DUMP) {
            throw new CliException(ExitCode.USAGE, "a snapshot holds at most " + Limits.MAX_DUMP + " items");
        }
        List<Block> blocks = new ArrayList<>();
        List<Map<String, Object>> errors = new ArrayList<>();
        for (Range r : ranges) {
            for (int start = r.address(); start < r.address() + r.count(); start += r.table().maxRead()) {
                read(context, r.unit(), r.table(), start,
                        Math.min(r.table().maxRead(), r.address() + r.count() - start), blocks, errors);
            }
        }
        return new Snapshot(context.session().target().describe(), blocks, errors, points);
    }

    /** Reads a block; after exception 2, its halves, to keep what exists around a hole. */
    private static void read(Context context, int unit, Table table, int address, int count, List<Block> blocks,
            List<Map<String, Object>> errors) {
        try {
            blocks.add(new Block(unit, table, address, Reads.items(context.session().client(), new UnitId(unit),
                    table, address, count)));
        } catch (ModbusExceptionResponse e) {
            if (count > 1 && e.exceptionCode().value() == 2) {
                int half = count / 2;
                read(context, unit, table, address, half, blocks, errors);
                read(context, unit, table, address + half, count - half, blocks, errors);
                return;
            }
            errors.add(error(unit, table, address, count, e));
        }
    }

    private static Map<String, Object> error(int unit, Table table, int address, int count, ModbusException e) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("unit", unit);
        m.put("table", table.label());
        m.put("address", address);
        m.put("count", count);
        m.put("error", e.getMessage());
        return m;
    }

    static Map<String, Object> json(Snapshot s, String time) {
        Map<String, Object> doc = new LinkedHashMap<>();
        doc.put("schema", SCHEMA);
        doc.put("time", time);
        doc.put("target", s.target());
        List<Object> points = new ArrayList<>();
        for (Point p : s.points()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("name", p.name());
            p.unit().ifPresent(u -> m.put("unit", u.value()));
            m.put("address", References.of(p));
            m.put("type", p.type().label());
            m.put("length", p.length());
            m.put("order", p.wordOrder().name().toLowerCase(java.util.Locale.ROOT));
            m.put("scale", p.scale().toPlainString());
            m.put("offset", p.offset().toPlainString());
            p.measure().ifPresent(u -> m.put("measure", u));
            p.bit().ifPresent(b -> m.put("bit", b));
            points.add(m);
        }
        doc.put("points", points);
        List<Object> blocks = new ArrayList<>();
        for (Block b : s.blocks()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("unit", b.unit());
            m.put("table", b.table().label());
            m.put("address", b.address());
            m.put("items", java.util.Arrays.stream(b.items()).boxed().toList());
            blocks.add(m);
        }
        doc.put("blocks", blocks);
        doc.put("errors", s.errors());
        return doc;
    }

    /** Reads a snapshot file. A file that is not a snapshot is a usage error. */
    static Snapshot load(Context context, String file) {
        Path path = context.host().directory().resolve(file);
        String text;
        try {
            text = SecureFiles.read(path, Limits.MAX_SNAPSHOT_BYTES);
        } catch (IOException e) {
            throw new CliException(ExitCode.USAGE, Text.escape(file) + ": cannot be read: " + SecureFiles.reason(e));
        }
        try {
            Map<String, Object> doc = JsonReader.readObject(text, new JsonReader.Limits(
                    (int) Limits.MAX_SNAPSHOT_BYTES, 16, 1_000_000, 4096));
            if (!SCHEMA.equals(doc.get("schema"))) {
                throw new IllegalArgumentException("the schema is not " + SCHEMA);
            }
            List<Block> blocks = new ArrayList<>();
            long total = 0;
            for (Object o : list(doc.get("blocks"))) {
                Map<?, ?> m = map(o);
                Table table = References.table((String) m.get("table")).orElseThrow();
                List<?> list = list(m.get("items"));
                int[] items = new int[list.size()];
                for (int i = 0; i < items.length; i++) {
                    items[i] = number(list.get(i), table.bits() ? 1 : 0xFFFF);
                }
                int address = number(m.get("address"), 0xFFFF);
                total += items.length;
                if (address + items.length > 0x10000 || total > Limits.MAX_DUMP) {
                    throw new IllegalArgumentException("a block is too long");
                }
                blocks.add(new Block(number(m.get("unit"), 255), table, address, items));
            }
            List<Point> points = new ArrayList<>();
            for (Object o : list(doc.get("points"))) {
                Map<String, String> fields = new LinkedHashMap<>();
                map(o).forEach((k, v) -> fields.put((String) k, String.valueOf(v)));
                points.add(PointCsv.point(fields));
            }
            return new Snapshot(String.valueOf(doc.get("target")), blocks, List.of(), points);
        } catch (JsonException | IllegalArgumentException | ClassCastException
                | java.util.NoSuchElementException e) {
            throw new CliException(ExitCode.USAGE, Text.escape(file) + ": not a snapshot: "
                    + Text.oneLine(String.valueOf(e.getMessage())));
        }
    }

    private static List<?> list(Object o) {
        if (o instanceof List<?> l) {
            return l;
        }
        throw new IllegalArgumentException("a list is missing");
    }

    private static Map<?, ?> map(Object o) {
        if (o instanceof Map<?, ?> m) {
            return m;
        }
        throw new IllegalArgumentException("an object is missing");
    }

    private static int number(Object o, int max) {
        int n = new java.math.BigDecimal(String.valueOf(o)).intValueExact();
        if (n < 0 || n > max) {
            throw new IllegalArgumentException("a number is out of range: " + n);
        }
        return n;
    }
}
