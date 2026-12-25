package com.monindo.protocol.modbus.cli.command;

import com.monindo.protocol.modbus.cli.CliException;
import com.monindo.protocol.modbus.cli.Context;
import com.monindo.protocol.modbus.cli.ExitCode;
import com.monindo.protocol.modbus.cli.config.Limits;
import com.monindo.protocol.modbus.cli.config.SiteProfile;
import com.monindo.protocol.modbus.cli.output.Text;
import com.monindo.protocol.modbus.UnitId;
import com.monindo.protocol.modbus.points.Point;
import com.monindo.protocol.modbus.cli.point.PointCsv;
import com.monindo.protocol.modbus.cli.point.References;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** The points that the arguments of a command name: points of the map, or addresses. */
final class Points {

    private Points() {
    }

    /** The point map of the site profile; empty without a profile. */
    static List<Point> map(Context context) {
        return context.session().profile().map(SiteProfile::points).orElse(List.of());
    }

    /**
     * The point of one argument: a name of the map, else an address.
     *
     * @throws CliException with {@link ExitCode#USAGE} for a text that is neither
     */
    static Point one(Context context, String argument, PointOptions options) {
        Optional<Point> named = map(context).stream().filter(p -> p.name().equals(argument)).findFirst();
        if (named.isPresent()) {
            if (options.anyGiven()) {
                throw new CliException(ExitCode.USAGE, "'" + Text.escape(argument) + "' is a point of the map: "
                        + "--type, --order, --scale, --offset and --length are for addresses");
            }
            return named.get();
        }
        try {
            Optional<References.Reference> ref = References.parse(argument);
            if (ref.isEmpty()) {
                throw new CliException(ExitCode.USAGE, "'" + Text.escape(argument) + "' is not a point of the map, "
                        + "nor an address such as hr:100 or 40101");
            }
            return address(ref.get(), options, 0);
        } catch (IllegalArgumentException e) {
            throw new CliException(ExitCode.USAGE, Text.escape(argument) + ": " + e.getMessage());
        }
    }

    private static Point address(References.Reference ref, PointOptions o, int index) {
        Map<String, String> f = new LinkedHashMap<>();
        f.put("name", "@");
        f.put("address", ref.table().label() + ":" + ref.address());
        put(f, "type", o.type);
        put(f, "order", o.order);
        put(f, "scale", o.scale);
        put(f, "offset", o.offset);
        put(f, "length", o.length);
        Point p = PointCsv.point(f);
        int address = p.address() + index * p.length();
        String name = ref.table().label() + ":" + address;
        Point.Builder b = switch (p.table()) {
            case COIL -> Point.coil(name, address);
            case DISCRETE_INPUT -> Point.discreteInput(name, address);
            case INPUT_REGISTER -> Point.inputRegister(name, address);
            case HOLDING_REGISTER -> Point.holdingRegister(name, address);
        };
        return b.type(p.type()).length(p.length()).wordOrder(p.wordOrder()).scale(p.scale()).offset(p.offset())
                .build();
    }

    /** The same point in the unit that a command asks. */
    static Point at(Point p, UnitId unit) {
        Point.Builder b = switch (p.table()) {
            case COIL -> Point.coil(p.name(), p.address());
            case DISCRETE_INPUT -> Point.discreteInput(p.name(), p.address());
            case INPUT_REGISTER -> Point.inputRegister(p.name(), p.address());
            case HOLDING_REGISTER -> Point.holdingRegister(p.name(), p.address());
        };
        b.type(p.type()).length(p.length()).wordOrder(p.wordOrder()).scale(p.scale()).offset(p.offset()).unit(unit);
        p.bit().ifPresent(b::bit);
        p.measure().ifPresent(b::measure);
        return b.build();
    }

    private static void put(Map<String, String> fields, String key, String value) {
        if (value != null) {
            fields.put(key, value);
        }
    }

    /**
     * The points of the arguments, with {@code --count} for addresses. Without arguments: every point of the map.
     */
    static List<Point> of(Context context, List<String> arguments, PointOptions options) {
        options.checkCount();
        List<Point> points = new ArrayList<>();
        if (arguments.isEmpty()) {
            points.addAll(map(context));
            if (points.isEmpty()) {
                throw new CliException(ExitCode.USAGE, "give the points to read, or a site profile with a point map");
            }
        }
        for (String a : arguments) {
            Point first = one(context, a, options);
            points.add(first);
            if (options.count > 1) {
                if (map(context).stream().anyMatch(p -> p.name().equals(a))) {
                    throw new CliException(ExitCode.USAGE, "--count is for addresses, not for points of the map");
                }
                References.Reference ref = new References.Reference(first.table(), first.address());
                for (int i = 1; i < options.count; i++) {
                    try {
                        points.add(address(ref, options, i));
                    } catch (IllegalArgumentException e) {
                        throw new CliException(ExitCode.USAGE, Text.escape(a) + ": " + e.getMessage());
                    }
                }
            }
        }
        if (points.size() > Limits.MAX_READ_POINTS) {
            throw new CliException(ExitCode.USAGE, "at most " + Limits.MAX_READ_POINTS + " points at once");
        }
        return points;
    }
}
