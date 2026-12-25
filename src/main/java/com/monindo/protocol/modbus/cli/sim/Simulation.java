package com.monindo.protocol.modbus.cli.sim;

import com.monindo.protocol.modbus.cli.point.References;
import com.monindo.protocol.modbus.cli.CliException;
import com.monindo.protocol.modbus.cli.ExitCode;
import com.monindo.protocol.modbus.cli.config.Yaml;
import com.monindo.protocol.modbus.cli.output.Text;
import com.monindo.protocol.modbus.cli.point.Codec;
import com.monindo.protocol.modbus.points.Table;
import com.monindo.protocol.modbus.points.ValueType;
import com.monindo.protocol.modbus.points.Point;
import com.monindo.protocol.modbus.cli.point.PointCsv;
import com.monindo.protocol.modbus.cli.serve.DeviceImage;
import com.monindo.protocol.modbus.server.ModbusDataModel;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeSet;
import java.util.function.Function;

/**
 * Simulated devices: points with a fixed value, a wave, a counter or a toggle. A generated value is a function of the
 * time since the start, computed when a client reads: nothing runs between requests.
 */
public final class Simulation {

    private static final int MAX_POINTS = 10_000;

    private record Entry(int unit, Point point, Generator generator) {
    }

    private final DeviceImage image = new DeviceImage();
    private final List<Entry> generated = new ArrayList<>();
    private final TreeSet<Integer> units = new TreeSet<>();
    private final Clock clock;
    private final long start;
    private int points;

    private Simulation(Clock clock) {
        this.clock = clock;
        this.start = clock.millis();
        image.beforeRead(this::refresh);
    }

    /** Gives the data model of the server to what builds the server, and returns what that makes. */
    public <T> T serve(Function<? super ModbusDataModel, T> server) {
        return server.apply(image);
    }

    /** The unit ids of the simulated devices. */
    public List<Integer> units() {
        return List.copyOf(units);
    }

    /** The number of points. */
    public int size() {
        return points;
    }

    private void refresh(int unit) {
        Duration elapsed = Duration.ofMillis(clock.millis() - start);
        for (Entry e : generated) {
            if (e.unit() == unit) {
                store(e.unit(), e.point(), e.generator().value(elapsed));
            }
        }
    }

    private void store(int unit, Point p, String value) {
        int[] items = p.table().bits() ? new int[] {Codec.bit(value) ? 1 : 0} : Codec.encode(p, value).toArray();
        image.put(unit, p.table(), p.address(), items);
    }

    private void add(int unit, Point p, boolean writable, Optional<String> value, Generator generator) {
        if (++points > MAX_POINTS) {
            throw new CliException(ExitCode.USAGE, "at most " + MAX_POINTS + " simulated points");
        }
        units.add(unit);
        image.add(unit, p, writable);
        value.ifPresent(v -> store(unit, p, v));
        if (generator != null) {
            store(unit, p, generator.value(Duration.ZERO));
            generated.add(new Entry(unit, p, generator));
        }
    }

    /**
     * A simulation without a point, for {@link #item}.
     *
     * @param clock the clock
     * @return the simulation
     */
    public static Simulation empty(Clock clock) {
        return new Simulation(clock);
    }

    /**
     * Adds one item with its value, as a snapshot holds it.
     *
     * @param unit the unit id
     * @param table the table
     * @param address the address
     * @param item the value: 0 or 1 for a bit
     */
    public void item(int unit, Table table, int address, int item) {
        units.add(unit);
        points++;
        Point p = PointCsv.point(Map.of("name", "item", "address", table.label() + ":" + address));
        image.add(unit, p, table.writable());
        image.put(unit, table, address, new int[] {item});
    }

    /**
     * Makes the points of a map, all zero; coils and holding registers are writable.
     *
     * @param map the points
     * @param defaultUnit the unit of a point without one
     * @param clock the clock
     * @return the simulation
     */
    public static Simulation of(List<Point> map, int defaultUnit, Clock clock) {
        Simulation s = new Simulation(clock);
        for (Point p : map) {
            int unit = References.unit(p).orElse(defaultUnit);
            if (!p.table().bits() && p.type() == ValueType.BOOL) {
                // The device has the whole register, also when the map names its bits.
                s.item(unit, p.table(), p.address(), 0);
                continue;
            }
            s.add(unit, p, p.table().writable(), Optional.empty(), null);
        }
        return s;
    }

    /**
     * Reads a simulation file.
     *
     * @throws CliException with {@link ExitCode#USAGE} for a file that is not valid
     */
    public static Simulation parse(String text, String file, int defaultUnit, Clock clock) {
        Yaml.YamlMap root = Yaml.readMap(text, file);
        Simulation s = new Simulation(clock);
        int unit = root.integer("unit", 0, 255).orElse(defaultUnit);
        root.map("identification").ifPresent(m -> {
            m.text("vendor").ifPresent(v -> s.image.identification(0, v));
            m.text("product").ifPresent(v -> s.image.identification(1, v));
            m.text("revision").ifPresent(v -> s.image.identification(2, v));
            m.noOtherKeys();
        });
        for (Yaml.YamlValue v : root.list("points")) {
            Yaml.YamlMap m = v.map();
            Map<String, String> fields = new LinkedHashMap<>();
            for (String k : m.keys()) {
                if (PointCsv.COLUMNS.contains(k)) {
                    m.text(k).ifPresent(t -> fields.put(k, t));
                }
            }
            try {
                Point p = PointCsv.served(fields);
                boolean writable = m.bool("writable").orElse(false);
                if (writable && !p.table().writable()) {
                    throw m.error("only coils and holding registers can be writable");
                }
                Optional<String> value = m.text("value");
                Generator generator = Generator.read(m, p).orElse(null);
                if (generator != null && (writable || value.isPresent())) {
                    throw m.error("a point with a wave, a count or a toggle has no value and is not writable");
                }
                m.noOtherKeys();
                s.add(References.unit(p).orElse(unit), p, writable, value, generator);
            } catch (IllegalArgumentException e) {
                throw m.error(Text.oneLine(e.getMessage()));
            }
        }
        if (s.points == 0) {
            throw root.error("the simulation has no point");
        }
        root.noOtherKeys();
        return s;
    }
}
