package com.monindo.protocol.modbus.cli.point;

import com.monindo.protocol.modbus.cli.CliException;
import com.monindo.protocol.modbus.cli.ExitCode;
import com.monindo.protocol.modbus.cli.output.Csv;
import com.monindo.protocol.modbus.cli.output.Text;
import com.monindo.protocol.modbus.WordOrder;
import com.monindo.protocol.modbus.UnitId;
import com.monindo.protocol.modbus.points.Point;
import com.monindo.protocol.modbus.points.PointMap;
import com.monindo.protocol.modbus.points.Table;
import com.monindo.protocol.modbus.points.ValueType;
import java.io.IOException;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * A point map as CSV, in the format of the library, and a point from named fields. A header line, then one point for each line. The columns {@code name} and {@code address} are
 * required; {@code unit}, {@code type}, {@code length}, {@code order}, {@code scale}, {@code offset},
 * {@code measure} and {@code bit} are optional.
 */
public final class PointCsv {

    /** The longest name and unit of measure that the library accepts. */
    private static final int MAX_TEXT = 64;

    /** The columns, in the order that the CLI writes. */
    public static final List<String> COLUMNS = List.of("name", "unit", "address", "type", "length", "order", "scale",
            "offset", "measure", "bit");

    private PointCsv() {
    }

    /**
     * The points of a file, and the problems of its lines.
     *
     * @param points the points that are valid
     * @param problems one text for each problem, with its line number
     */
    public record Result(List<Point> points, List<String> problems) {

        /** Copies the lists. */
        public Result {
            points = List.copyOf(points);
            problems = List.copyOf(problems);
        }
    }

    /** Reads a map. A line with a problem gives no point. */
    public static Result read(String text) {
        try {
            PointMap.CsvResult r = PointMap.readCsv(new StringReader(text));
            return new Result(r.map().points(), r.problems());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Makes a point from the text of its fields.
     *
     * @param f the fields by column name
     * @return the point
     * @throws IllegalArgumentException for a field that is missing or not valid
     */
    public static Point point(Map<String, String> f) {
        String name = f.get("name");
        if (name == null || name.isBlank() || name.length() > 64) {
            throw new IllegalArgumentException("a point needs a name of 1 to 64 characters");
        }
        if (References.parse(name).isPresent()) {
            throw new IllegalArgumentException("the name '" + name + "' looks like an address");
        }
        References.Reference ref = Optional.ofNullable(f.get("address")).flatMap(References::parse)
                .orElseThrow(() -> new IllegalArgumentException("the address must be table:address or the 5 or 6 "
                        + "digit form"));
        String typeName = f.getOrDefault("type", ref.table().bits() ? "bool" : "uint16");
        ValueType type = Arrays.stream(ValueType.values()).filter(v -> v.label().equals(typeName)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("unknown type '" + typeName + "'"));
        Point.Builder b = switch (ref.table()) {
            case COIL -> Point.coil(name, ref.address());
            case DISCRETE_INPUT -> Point.discreteInput(name, ref.address());
            case INPUT_REGISTER -> Point.inputRegister(name, ref.address());
            case HOLDING_REGISTER -> Point.holdingRegister(name, ref.address());
        };
        if (f.containsKey("bit")) {
            if (f.containsKey("type") && type != ValueType.BOOL) {
                throw new IllegalArgumentException("a bit of a register has the type bool");
            }
            b.bit(whole(f.get("bit"), 0, 15, "bit"));
        } else {
            b.type(type);
        }
        if (f.containsKey("length")) {
            b.length(whole(f.get("length"), 1, 125, "length"));
        } else if (type == ValueType.STRING) {
            throw new IllegalArgumentException("a string needs a length in registers");
        }
        WordOrder order = WordOrder.ABCD;
        if (f.containsKey("order")) {
            try {
                order = WordOrder.valueOf(f.get("order").toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException("the order is abcd, cdab, badc or dcba", e);
            }
        }
        b.wordOrder(order);
        if (f.containsKey("unit")) {
            b.unit(new UnitId(whole(f.get("unit"), 0, 255, "unit")));
        }
        b.scale(number(f.getOrDefault("scale", "1"), "scale"));
        b.offset(number(f.getOrDefault("offset", "0"), "offset"));
        String measure = f.getOrDefault("measure", "").strip();
        if (!measure.isEmpty()) {
            b.measure(measure);
        }
        return b.build();
    }

    /**
     * Makes a point that a device of this program serves.
     *
     * @param f the fields by column name
     * @return the point
     * @throws IllegalArgumentException for a field that is missing or not valid, or a bool in a register: a device
     *                                  serves the whole register
     */
    public static Point served(Map<String, String> f) {
        Point p = point(f);
        if (!p.table().bits() && p.type() == ValueType.BOOL) {
            throw new IllegalArgumentException("a register cannot be served as a bool: give the whole register as "
                    + "uint16");
        }
        return p;
    }

    /**
     * Writes a map. A field that a spreadsheet could run as a formula is neutralised ({@link Csv#neutralise}), so a
     * name or a unit of measure of that kind changes when the map is read again.
     *
     * @throws CliException if a neutralised name or unit of measure is longer than the library accepts
     */
    public static String write(List<Point> points) {
        StringBuilder sb = new StringBuilder();
        try {
            PointMap.of(points).toCsv(sb);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        // The library writes the exact text. No field holds a line break, so each line is one point.
        StringBuilder safe = new StringBuilder();
        sb.toString().lines().forEach(line -> {
            List<String> fields = Csv.parse(line);
            for (String field : fields) {
                if (Csv.neutralise(field).length() > MAX_TEXT) {
                    throw new CliException(ExitCode.USAGE, "a name or unit of measure that starts like a formula "
                            + "must have at most " + (MAX_TEXT - 1) + " characters: " + Text.escape(field));
                }
            }
            safe.append(Csv.line(fields));
        });
        return safe.toString();
    }

    private static int whole(String text, int min, int max, String what) {
        try {
            int n = Integer.parseInt(text);
            if (n >= min && n <= max) {
                return n;
            }
        } catch (NumberFormatException e) {
            // reported below
        }
        throw new IllegalArgumentException(what + " must be " + min + " to " + max);
    }

    private static BigDecimal number(String text, String what) {
        try {
            BigDecimal d = new BigDecimal(text);
            if (text.length() <= 32 && Math.abs((long) d.scale()) <= 30) {
                return d;
            }
        } catch (NumberFormatException e) {
            // reported below
        }
        throw new IllegalArgumentException(what + " must be a number");
    }
}
