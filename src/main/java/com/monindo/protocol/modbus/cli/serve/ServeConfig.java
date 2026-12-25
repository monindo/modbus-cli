package com.monindo.protocol.modbus.cli.serve;

import com.monindo.protocol.modbus.cli.config.Durations;
import com.monindo.protocol.modbus.cli.config.Limits;
import com.monindo.protocol.modbus.cli.config.Yaml;
import com.monindo.protocol.modbus.cli.output.Text;
import com.monindo.protocol.modbus.cli.point.Codec;
import com.monindo.protocol.modbus.points.Point;
import com.monindo.protocol.modbus.cli.point.PointCsv;
import com.monindo.protocol.modbus.cli.point.References;
import com.monindo.protocol.modbus.cli.sim.Generator;
import java.math.BigDecimal;
import java.net.URI;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeSet;

/**
 * The configuration of {@code serve}: the points of one or more units, where each value comes from, and what a write
 * runs.
 *
 * @param points the points
 * @param identification the identification objects of a unit, by object id
 * @param concurrency the number of scripts and requests that run at the same time
 */
public record ServeConfig(List<Entry> points, Map<Integer, Map<Integer, String>> identification, int concurrency) {

    static final Duration PERIOD = Duration.ofSeconds(10);
    private static final Duration MIN_PERIOD = Duration.ofMillis(500);
    private static final Duration MIN_TIMEOUT = Duration.ofMillis(100);
    private static final List<String> SOURCES = List.of("value", "exec", "file", "http", "stdin", "wave", "count",
            "toggle");

    public ServeConfig {
        points = List.copyOf(points);
        identification = Map.copyOf(identification);
    }

    /** What happens to a point when its source fails. */
    public enum OnFailure {
        /** A read gives exception 04, server device failure. */
        EXCEPTION,
        /** A read gives the last value. */
        KEEP
    }

    /** Where the value of a point comes from. */
    public sealed interface Source {
    }

    /** A constant, until a master writes the point. */
    public record Constant(String value) implements Source {
    }

    /** The first line or the JSON of the output of a program. */
    public record Exec(List<String> command, Map<String, String> env, Duration every, Duration timeout,
            Optional<String> pointer) implements Source {
        public Exec {
            command = List.copyOf(command);
            env = Map.copyOf(env);
        }
    }

    /** The content of a file. */
    public record FileRead(Path path, Duration every, Optional<String> pointer) implements Source {
    }

    /** The answer of an HTTP GET. */
    public record Http(URI url, Duration every, Duration timeout, Optional<String> pointer) implements Source {
    }

    /** JSON lines on standard input. */
    public record Stdin(Optional<Duration> staleAfter) implements Source {
    }

    /** A wave, a count or a toggle. */
    public record Generated(Generator generator, String definition) implements Source {
    }

    /** The program that a write runs, before the answer to the master. */
    public record OnWrite(List<String> command, Map<String, String> env, Duration timeout) {
        public OnWrite {
            command = List.copyOf(command);
            env = Map.copyOf(env);
        }
    }

    /** One point of one unit. */
    public record Entry(int unit, Point point, boolean writable, Optional<Source> source, OnFailure onFailure,
            Optional<References.Reference> status, Optional<BigDecimal> min, Optional<BigDecimal> max,
            Optional<OnWrite> onWrite) {

        /** The name in messages. */
        String label() {
            return "unit " + unit + " " + Text.escape(point.name());
        }

        /** Why a value is not in the limits of the point; empty when it is. */
        Optional<String> outside(int[] items) {
            if (point.table().bits() || min.isEmpty() && max.isEmpty()) {
                return Optional.empty();
            }
            Object v = Codec.decode(point, com.monindo.protocol.modbus.RegisterValues.of(items));
            if (!(v instanceof BigDecimal d)) {
                return Optional.of("the value is not a number");
            }
            if (min.isPresent() && d.compareTo(min.get()) < 0) {
                return Optional.of(d.toPlainString() + " is under the minimum " + min.get().toPlainString());
            }
            if (max.isPresent() && d.compareTo(max.get()) > 0) {
                return Optional.of(d.toPlainString() + " is over the maximum " + max.get().toPlainString());
            }
            return Optional.empty();
        }

        /** The items of a value in text. */
        int[] items(String text) {
            return point.table().bits() ? new int[] {Codec.bit(text) ? 1 : 0} : Codec.encode(point, text).toArray();
        }
    }

    /** The unit ids, in order. */
    public List<Integer> units() {
        TreeSet<Integer> units = new TreeSet<>(identification.keySet());
        points.forEach(p -> units.add(p.unit()));
        return List.copyOf(units);
    }

    /**
     * Reads a configuration.
     *
     * @param text the YAML
     * @param file the file name, for messages
     * @param base the directory of the relative paths
     * @param defaultUnit the unit of a point when neither the point nor the file gives one
     * @return the configuration
     * @throws com.monindo.protocol.modbus.cli.CliException for a file that is not valid, with the line and column
     */
    public static ServeConfig parse(String text, String file, Path base, int defaultUnit) {
        Yaml.YamlMap root = Yaml.readMap(text, file);
        List<Entry> points = new ArrayList<>();
        Map<Integer, Map<Integer, String>> identification = new HashMap<>();
        int unit = root.integer("unit", 0, 255).orElse(defaultUnit);
        int concurrency = root.integer("concurrency", 1, 64).orElse(4);
        identification(root).ifPresent(i -> identification.put(unit, i));
        for (Yaml.YamlValue v : root.list("points")) {
            points.add(entry(v.map(), unit, base));
        }
        for (Yaml.YamlValue v : root.list("units")) {
            Yaml.YamlMap m = v.map();
            int id = m.integer("unit", 0, 255).orElseThrow(() -> m.error("unit is needed"));
            identification(m).ifPresent(i -> identification.put(id, i));
            for (Yaml.YamlValue p : m.list("points")) {
                points.add(entry(p.map(), id, base));
            }
            m.noOtherKeys();
        }
        root.noOtherKeys();
        if (points.isEmpty()) {
            throw root.error("the configuration has no point");
        }
        if (points.size() > Limits.MAX_SERVE_POINTS) {
            throw root.error("at most " + Limits.MAX_SERVE_POINTS + " points");
        }
        check(root, points);
        return new ServeConfig(points, identification, concurrency);
    }

    private static Optional<Map<Integer, String>> identification(Yaml.YamlMap owner) {
        return owner.map("identification").map(m -> {
            Map<Integer, String> objects = new LinkedHashMap<>();
            m.text("vendor").ifPresent(v -> objects.put(0, v));
            m.text("product").ifPresent(v -> objects.put(1, v));
            m.text("revision").ifPresent(v -> objects.put(2, v));
            m.noOtherKeys();
            return objects;
        });
    }

    private static void check(Yaml.YamlMap root, List<Entry> points) {
        Map<String, String> items = new HashMap<>();
        Map<String, String> names = new HashMap<>();
        for (Entry e : points) {
            if (names.put(e.unit() + " " + e.point().name(), "") != null) {
                throw root.error(e.label() + ": the name is given twice");
            }
            for (int i = 0; i < e.point().length(); i++) {
                String other = items.put(e.unit() + " " + e.point().table() + " " + (e.point().address() + i),
                        e.label());
                if (other != null) {
                    throw root.error(e.label() + " and " + other + " use the same address");
                }
            }
        }
        for (Entry e : points) {
            e.status().ifPresent(s -> {
                if (items.put(e.unit() + " " + s.table() + " " + s.address(), e.label()) != null) {
                    throw root.error(e.label() + ": the status address is in use");
                }
            });
        }
    }

    private static Entry entry(Yaml.YamlMap m, int unit, Path base) {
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
            long sources = SOURCES.stream().filter(m::has).count();
            if (sources > 1) {
                throw m.error("give one source: " + String.join(", ", SOURCES));
            }
            Optional<Source> source = source(m, p, base);
            if (sources == 0 && !writable) {
                throw m.error("a point needs a source (" + String.join(", ", SOURCES) + ") or writable: true");
            }
            OnFailure onFailure = switch (m.text("on-failure").orElse("exception")) {
                case "exception" -> OnFailure.EXCEPTION;
                case "keep" -> OnFailure.KEEP;
                default -> throw m.error("on-failure is exception or keep");
            };
            Optional<References.Reference> status = m.text("status").map(t -> References.parse(t)
                    .filter(r -> r.table().bits())
                    .orElseThrow(() -> m.error("status is the address of a coil or a discrete input")));
            Optional<BigDecimal> min = decimal(m, "min");
            Optional<BigDecimal> max = decimal(m, "max");
            Optional<OnWrite> onWrite = m.map("on-write").map(w -> {
                OnWrite o = new OnWrite(command(w, base), env(w), duration(w, "timeout", Duration.ofSeconds(2),
                        MIN_TIMEOUT, Duration.ofSeconds(30)));
                w.noOtherKeys();
                return o;
            });
            if (onWrite.isPresent() && !writable) {
                throw m.error("on-write needs writable: true");
            }
            Entry e = new Entry(m.integer("unit", 0, 255).orElse(unit), p, writable, source, onFailure, status, min,
                    max, onWrite);
            m.noOtherKeys();
            if (source.orElse(null) instanceof Constant c) {
                e.outside(e.items(c.value())).ifPresent(why -> {
                    throw m.error(why);
                });
            }
            return e;
        } catch (IllegalArgumentException e) {
            throw m.error(Text.oneLine(e.getMessage()));
        }
    }

    private static Optional<Source> source(Yaml.YamlMap m, Point p, Path base) {
        Optional<String> value = m.text("value");
        if (value.isPresent()) {
            return Optional.of(new Constant(value.get()));
        }
        Optional<Generator> generator = Generator.read(m, p);
        if (generator.isPresent()) {
            String definition = m.map("wave").or(() -> m.map("count")).map(g -> String.join(",", g.keys().stream()
                    .map(k -> k + "=" + g.text(k).orElse("")).toList())).orElseGet(() -> m.text("toggle").orElse(""));
            return Optional.of(new Generated(generator.get(), definition));
        }
        Optional<Yaml.YamlMap> exec = m.map("exec");
        if (exec.isPresent()) {
            Yaml.YamlMap x = exec.get();
            Exec e = new Exec(command(x, base), env(x), period(x),
                    duration(x, "timeout", Duration.ofSeconds(5), MIN_TIMEOUT, Duration.ofMinutes(10)), pointer(x));
            x.noOtherKeys();
            return Optional.of(e);
        }
        Optional<Yaml.YamlMap> file = m.map("file");
        if (file.isPresent()) {
            Yaml.YamlMap f = file.get();
            Path path = base.resolve(f.text("path").orElseThrow(() -> f.error("path is needed")));
            FileRead r = new FileRead(path, period(f), pointer(f));
            f.noOtherKeys();
            return Optional.of(r);
        }
        Optional<Yaml.YamlMap> http = m.map("http");
        if (http.isPresent()) {
            Yaml.YamlMap h = http.get();
            String text = h.text("url").orElseThrow(() -> h.error("url is needed"));
            URI url = URI.create(text);
            if (!("http".equals(url.getScheme()) || "https".equals(url.getScheme())) || url.getHost() == null) {
                throw h.error("url: an http or https address");
            }
            Http r = new Http(url, period(h),
                    duration(h, "timeout", Duration.ofSeconds(10), MIN_TIMEOUT, Duration.ofMinutes(10)), pointer(h));
            h.noOtherKeys();
            return Optional.of(r);
        }
        if (m.has("stdin")) {
            Yaml.YamlValue v = m.value("stdin").orElseThrow();
            if (v.isMap()) {
                Yaml.YamlMap s = v.map();
                Optional<Duration> stale = s.has("stale-after") ? Optional.of(duration(s, "stale-after", PERIOD,
                        MIN_PERIOD, Duration.ofDays(1))) : Optional.empty();
                s.noOtherKeys();
                return Optional.of(new Stdin(stale));
            }
            if (!v.text().equals("true")) {
                throw v.error("stdin: true, or {stale-after: DURATION}");
            }
            return Optional.of(new Stdin(Optional.empty()));
        }
        return Optional.empty();
    }

    private static Duration period(Yaml.YamlMap m) {
        return duration(m, "every", PERIOD, MIN_PERIOD, Duration.ofDays(1));
    }

    private static Duration duration(Yaml.YamlMap m, String key, Duration otherwise, Duration min, Duration max) {
        Optional<String> text = m.text(key);
        if (text.isEmpty()) {
            return otherwise;
        }
        return Durations.parse(text.get()).filter(d -> Durations.within(d, min, max)).orElseThrow(() -> m.error(key
                + ": a duration from " + Durations.format(min) + " to " + Durations.format(max)));
    }

    private static Optional<String> pointer(Yaml.YamlMap m) {
        Optional<String> pointer = m.text("pointer");
        if (pointer.isPresent() && !JsonPointer.valid(pointer.get())) {
            throw m.error("pointer: a JSON pointer such as /sensor/temperature");
        }
        return pointer;
    }

    /** A list of the program and its arguments. There is no shell. A program with a path is relative to the file. */
    private static List<String> command(Yaml.YamlMap m, Path base) {
        Yaml.YamlValue v = m.value("command").orElseThrow(() -> m.error("command is needed"));
        List<Yaml.YamlValue> items = v.list();
        if (items.size() == 1 && items.get(0) == v) {
            throw v.error("command is a list: [program, argument, ...]");
        }
        List<String> command = new ArrayList<>(items.stream().map(Yaml.YamlValue::text).toList());
        if (command.isEmpty() || command.size() > 64 || command.stream().anyMatch(a -> a.length() > 4096)
                || command.get(0).isBlank()) {
            throw v.error("command: 1 to 64 texts of at most 4096 characters");
        }
        if (command.get(0).contains("/") || command.get(0).contains("\\")) {
            command.set(0, base.resolve(command.get(0)).toAbsolutePath().toString());
        }
        return command;
    }

    private static Map<String, String> env(Yaml.YamlMap m) {
        Map<String, String> env = new LinkedHashMap<>();
        m.map("env").ifPresent(e -> {
            for (String k : e.keys()) {
                if (!k.matches("[A-Za-z_][A-Za-z0-9_]*") || k.startsWith("MODBUS_")) {
                    throw e.error("env: a variable name that does not start with MODBUS_");
                }
                env.put(k, e.text(k).orElse(""));
            }
        });
        return env;
    }

    private static Optional<BigDecimal> decimal(Yaml.YamlMap m, String key) {
        return m.text(key).map(t -> {
            try {
                return new BigDecimal(t);
            } catch (NumberFormatException e) {
                throw m.error(key + ": expected a number");
            }
        });
    }
}
