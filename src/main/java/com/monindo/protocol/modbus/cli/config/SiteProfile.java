package com.monindo.protocol.modbus.cli.config;

import com.monindo.protocol.modbus.cli.CliException;
import com.monindo.protocol.modbus.cli.ExitCode;
import com.monindo.protocol.modbus.cli.output.Text;
import com.monindo.protocol.modbus.client.RegisterWrites;
import com.monindo.protocol.modbus.points.Point;
import com.monindo.protocol.modbus.cli.point.PointCsv;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.regex.Pattern;

/**
 * A site profile, {@code <config dir>/sites/<name>.yaml}: the target, the TLS files, the safety settings, the point
 * map and what an agent may write. Immutable.
 *
 * @param name the name of the profile
 * @param target where the devices are
 * @param unit the unit id of the requests
 * @param tls the files of Modbus/TCP Security
 * @param readOnly whether every change is refused
 * @param timeout the time to wait for an answer
 * @param retries the retries of a read
 * @param registerWrites the functions that the devices have to write holding registers
 * @param points the point map
 * @param agentWrites what an agent may write
 * @param file the file of the profile
 * @param description one line on the site, for a person
 * @param devices the names of the units behind the target
 */
public record SiteProfile(String name, Optional<Target> target, OptionalInt unit, Optional<TlsFiles> tls,
        boolean readOnly, Optional<Duration> timeout, OptionalInt retries,
        Optional<RegisterWrites> registerWrites, List<Point> points, List<WriteGrant> agentWrites, String file,
        Optional<String> description, SortedMap<Integer, String> devices) {

    /** The longest description, in characters. */
    public static final int MAX_DESCRIPTION = 200;

    /** A valid profile name. */
    public static final Pattern NAME = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]{0,63}");

    /**
     * The PEM files of Modbus/TCP Security.
     *
     * @param certificate the certificate chain of this side
     * @param key its private key, PKCS#8
     * @param ca the certificate authorities of the peers
     * @param verifyHostname whether a client checks the host name of the server
     */
    public record TlsFiles(Path certificate, Path key, List<Path> ca, boolean verifyHostname) {

        /** Copies the list. */
        public TlsFiles {
            ca = List.copyOf(ca);
        }
    }

    /**
     * A point that an agent may write.
     *
     * @param point the name of the point
     * @param min the smallest value, if limited
     * @param max the largest value, if limited
     * @param where where the entry is
     */
    public record WriteGrant(String point, Optional<BigDecimal> min, Optional<BigDecimal> max, String where) {
    }

    /** Copies the lists. */
    public SiteProfile {
        points = List.copyOf(points);
        agentWrites = List.copyOf(agentWrites);
        devices = Collections.unmodifiableSortedMap(new TreeMap<>(devices));
    }

    /** The same profile with more points; a new point replaces one with the same name. */
    public SiteProfile withPoints(List<Point> more) {
        Map<String, Point> all = new LinkedHashMap<>();
        points.forEach(p -> all.put(p.name(), p));
        more.forEach(p -> all.put(p.name(), p));
        return new SiteProfile(name, target, unit, tls, readOnly, timeout, retries, registerWrites, List.copyOf(all.values()),
                agentWrites, file, description, devices);
    }

    /**
     * Reads a CSV point map file; each line must be valid.
     *
     * @throws CliException with {@link ExitCode#USAGE} for a file that cannot be read or has a problem
     */
    public static List<Point> points(Path csv) {
        String text;
        try {
            text = SecureFiles.read(csv, Limits.MAX_CONFIG_BYTES);
        } catch (IOException e) {
            throw new CliException(ExitCode.USAGE, csv + ": cannot be read: " + SecureFiles.reason(e));
        }
        PointCsv.Result r = PointCsv.read(text);
        if (!r.problems().isEmpty()) {
            throw new CliException(ExitCode.USAGE, csv + ": " + Text.oneLine(r.problems().get(0))
                    + (r.problems().size() > 1 ? " ('modbus map check' lists all)" : ""));
        }
        return r.points();
    }

    /**
     * Reads the text of a profile.
     *
     * @param name the name of the profile
     * @param text the YAML text
     * @param file the file, for the messages and the relative paths
     * @return the profile
     * @throws CliException with {@link ExitCode#USAGE} for a profile that is not valid
     */
    public static SiteProfile parse(String name, String text, String file) {
        Path base = Optional.ofNullable(Path.of(file).toAbsolutePath().getParent()).orElse(Path.of(""));
        Yaml.YamlMap root = Yaml.readMap(text, file);
        Optional<Target> target = root.map("target").flatMap(m -> {
            Map<String, String> keys = new LinkedHashMap<>();
            for (String k : m.keys()) {
                if (!Targets.KINDS.contains(k) && !Targets.LINE.contains(k)) {
                    throw m.error("unknown key '" + Text.escape(k) + "'");
                }
                keys.put(k, m.text(k).orElseThrow(() -> m.error(k + " needs a value")));
            }
            return Targets.of(keys, "target.");
        });
        OptionalInt unit = root.integer("unit", 0, 255);
        Optional<TlsFiles> tls = root.map("tls").map(m -> {
            TlsFiles files = tlsFiles(m, base);
            m.noOtherKeys();
            return files;
        });
        boolean readOnly = root.bool("read-only").orElse(false);
        Optional<Duration> timeout = Optional.empty();
        OptionalInt retries = OptionalInt.empty();
        Optional<Yaml.YamlMap> timeouts = root.map("timeouts");
        if (timeouts.isPresent()) {
            Yaml.YamlMap m = timeouts.get();
            timeout = m.value("request").map(v -> Durations.parse(v.text())
                    .filter(d -> Durations.within(d, Limits.MIN_TIMEOUT, Limits.MAX_TIMEOUT))
                    .orElseThrow(() -> v.error("request: a duration from 100ms to 60s")));
            retries = m.integer("retries", 0, Limits.MAX_RETRIES);
            m.noOtherKeys();
        }
        Optional<RegisterWrites> registerWrites = root.value("register-writes").map(v -> registerWrites(v.text())
                .orElseThrow(() -> v.error("register-writes: both, single or multiple")));
        Map<String, Point> points = new LinkedHashMap<>();
        for (Yaml.YamlValue v : root.list("points")) {
            Yaml.YamlMap m = v.map();
            Map<String, String> fields = new LinkedHashMap<>();
            for (String k : m.keys()) {
                if (!PointCsv.COLUMNS.contains(k)) {
                    throw m.error("unknown key '" + Text.escape(k) + "'");
                }
                m.text(k).ifPresent(t -> fields.put(k, t));
            }
            Point p;
            try {
                p = PointCsv.point(fields);
            } catch (IllegalArgumentException e) {
                throw m.error(Text.oneLine(e.getMessage()));
            }
            if (points.put(p.name(), p) != null) {
                throw m.error("the name '" + Text.escape(p.name()) + "' is given twice");
            }
        }
        root.text("points-file").ifPresent(f -> {
            for (Point p : points(base.resolve(f))) {
                points.put(p.name(), p);
            }
        });
        List<WriteGrant> grants = new ArrayList<>();
        Optional<Yaml.YamlMap> mcp = root.map("mcp");
        if (mcp.isPresent()) {
            for (Yaml.YamlValue v : mcp.get().list("writable")) {
                Yaml.YamlMap m = v.map();
                grants.add(new WriteGrant(m.text("point").orElseThrow(() -> m.error("a grant needs a point")),
                        m.decimal("min"), m.decimal("max"), m.where()));
                m.noOtherKeys();
            }
            mcp.get().noOtherKeys();
        }
        if (grants.size() > Limits.MAX_GRANTS) {
            throw root.error("mcp.writable holds at most " + Limits.MAX_GRANTS + " entries");
        }
        Optional<String> description = root.value("description").map(v -> {
            String problem = descriptionProblem(v.text());
            if (problem != null) {
                throw v.error(problem);
            }
            return v.text();
        });
        SortedMap<Integer, String> devices = new TreeMap<>();
        root.map("devices").ifPresent(m -> {
            for (String k : m.keys()) {
                try {
                    device(devices, k, m.text(k).orElse(""));
                } catch (IllegalArgumentException e) {
                    throw m.error("devices: " + e.getMessage());
                }
            }
        });
        root.noOtherKeys();
        return new SiteProfile(name, target, unit, tls, readOnly, timeout, retries, registerWrites, List.copyOf(points.values()),
                grants, file, description, devices);
    }

    /** Why a text cannot be a description, or {@code null}. */
    public static String descriptionProblem(String text) {
        return text.isBlank() || text.length() > MAX_DESCRIPTION || text.chars().anyMatch(Character::isISOControl)
                ? "description: one line of 1 to " + MAX_DESCRIPTION + " characters" : null;
    }

    /**
     * Gives a unit a name.
     *
     * @throws IllegalArgumentException for a unit or a name that is not valid, or a name that another unit has
     */
    public static void device(SortedMap<Integer, String> devices, String unit, String name) {
        if (!unit.matches("[0-9]{1,3}") || Integer.parseInt(unit) > 255) {
            throw new IllegalArgumentException("a unit is a number from 0 to 255");
        }
        if (!NAME.matcher(name).matches()) {
            throw new IllegalArgumentException("a name has letters, digits, '.', '-' and '_', at most 64 characters");
        }
        int number = Integer.parseInt(unit);
        if (devices.entrySet().stream().anyMatch(d -> d.getKey() != number && d.getValue().equals(name))) {
            throw new IllegalArgumentException("two units have the name " + name);
        }
        devices.put(number, name);
    }

    /** The value of {@code register-writes}: {@code both}, {@code single} or {@code multiple}; else empty. */
    public static Optional<RegisterWrites> registerWrites(String text) {
        return switch (text) {
            case "both" -> Optional.of(RegisterWrites.BOTH);
            case "single" -> Optional.of(RegisterWrites.SINGLE_ONLY);
            case "multiple" -> Optional.of(RegisterWrites.MULTIPLE_ONLY);
            default -> Optional.empty();
        };
    }

    /** The text of {@link #registerWrites(String)} for a value. */
    public static String text(RegisterWrites functions) {
        return switch (functions) {
            case BOTH -> "both";
            case SINGLE_ONLY -> "single";
            case MULTIPLE_ONLY -> "multiple";
        };
    }

    /** The {@code certificate}, {@code key}, {@code ca} and {@code verify-hostname} keys of a mapping. */
    public static TlsFiles tlsFiles(Yaml.YamlMap m, Path base) {
        Path certificate = base.resolve(m.text("certificate").orElseThrow(() -> m.error("tls needs a certificate")));
        Path key = base.resolve(m.text("key").orElseThrow(() -> m.error("tls needs a key")));
        List<Path> ca = m.list("ca").stream().map(v -> base.resolve(v.text())).toList();
        if (ca.isEmpty()) {
            throw m.error("tls needs a ca: the public authorities of Java are not used");
        }
        return new TlsFiles(certificate, key, ca, m.bool("verify-hostname").orElse(true));
    }
}
