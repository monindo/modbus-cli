package com.monindo.protocol.modbus.cli.ui;

import com.monindo.protocol.modbus.cli.CliException;
import com.monindo.protocol.modbus.cli.Context;
import com.monindo.protocol.modbus.cli.Host;
import com.monindo.protocol.modbus.cli.Line;
import com.monindo.protocol.modbus.cli.Main;
import com.monindo.protocol.modbus.cli.Session;
import com.monindo.protocol.modbus.cli.config.Dirs;
import com.monindo.protocol.modbus.cli.config.Profiles;
import com.monindo.protocol.modbus.cli.config.SiteProfile;
import com.monindo.protocol.modbus.cli.config.Target;
import com.monindo.protocol.modbus.cli.output.Text;
import com.monindo.protocol.modbus.cli.point.Codec;
import com.monindo.protocol.modbus.cli.point.References;
import com.monindo.protocol.modbus.RegisterValues;
import com.monindo.protocol.modbus.points.Point;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * What the page works on: the target of the start or a saved site, and the settings that a person can change in the
 * page. A read-only lock of the start stays for every site. Thread-safe.
 */
public final class Desk {

    /** The most configurations of {@code serve} that the start can name. */
    public static final int MAX_SERVE = 16;
    private static final Pattern SET = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]{0,63}");
    /** The name of the TLS file of the start, in the page. */
    static final String START_TLS = "start";

    /**
     * What the command line of {@code ui} gives.
     *
     * @param target the options that name the target and the site; empty when the person chooses in the page
     * @param problem why the default site cannot be used, if so
     * @param targetKeys the target options only
     * @param settings the options of the settings: {@code --timeout}, {@code --retries} and the others
     * @param readOnly whether {@code --read-only} is given
     * @param tls the file of {@code --tls-files}, absolute
     * @param serve the configurations of {@code --serve-config}, absolute
     */
    public record Start(List<String> target, Optional<String> problem, List<String> targetKeys,
            Map<String, String> settings, boolean readOnly, Optional<Path> tls, List<Path> serve) {

        /** Copies the collections. */
        public Start {
            target = List.copyOf(target);
            targetKeys = List.copyOf(targetKeys);
            settings = Map.copyOf(settings);
            serve = List.copyOf(serve);
        }
    }

    /**
     * What an operation runs on: a picture of the desk at one time.
     *
     * @param name the site, else the address: what a person types to confirm
     * @param target the options that name the target and the site
     * @param targetKeys the target options only, for a server on the serial line
     * @param site the option of the site, or empty
     * @param settings the options of the settings
     * @param line the serial line, or empty
     */
    record Place(String name, String address, List<String> target, List<String> targetKeys, List<String> site,
            List<String> settings, boolean readOnly, Optional<Line> line) {
    }

    /**
     * A device that the person typed.
     *
     * @param arguments what the page gave, for a next time
     * @param options the options of the target
     */
    private record Typed(Map<String, Object> arguments, List<String> options, boolean readOnly) {
    }

    /** What the options of a place say, without a connection. Without a target, {@code target} is {@code null}. */
    private record Look(Optional<String> site, Target target, String lock, List<Point> points, Integer unit,
            Map<String, Object> settings) {
    }

    private static final List<String> SETTINGS = List.of("unit", "timeout", "retries", "register-writes");

    private final Host host;
    private final Start start;
    private final Map<String, Line> lines = new HashMap<>();
    private final Memory memory;
    /** The site that the person chose; empty for a typed device or the target of the start. */
    private Optional<String> chosen = Optional.empty();
    private Optional<Typed> typed = Optional.empty();
    private Map<String, String> settings;
    private boolean anomalyReports;
    private boolean verbose;
    private Look look;

    /**
     * Makes the desk.
     *
     * @throws CliException when the start names no valid target
     */
    public Desk(Host host, Start start, boolean anomalyReports, boolean verbose) {
        this.host = host.forJob(q -> Optional.empty(), (name, action) -> () -> { }, host.directory(), p -> { },
                Optional.empty());
        this.start = start;
        this.settings = start.settings();
        this.anomalyReports = anomalyReports;
        this.verbose = verbose;
        this.look = look(chosen, typed, settings);
        this.memory = new Memory(Dirs.of(host).state());
        remember();
    }

    private List<String> target(Optional<String> site, Optional<Typed> device) {
        return site.map(s -> List.of("--site=" + s)).or(() -> device.map(Typed::options)).orElse(start.target());
    }

    private static List<String> options(Map<String, String> settings) {
        return SETTINGS.stream().filter(settings::containsKey).map(k -> "--" + k + "=" + settings.get(k)).toList();
    }

    private Look look(Optional<String> site, Optional<Typed> device, Map<String, String> with) {
        List<String> line = new ArrayList<>(target(site, device));
        line.addAll(options(with));
        if (start.readOnly()) {
            line.add("--read-only");
        }
        Look found = Main.look(line, host, Desk::look);
        return found.lock() == null && device.filter(Typed::readOnly).isPresent()
                ? new Look(found.site(), found.target(), "you chose read-only when you connected", found.points(),
                        found.unit(), found.settings()) : found;
    }

    private static Look look(Context context) {
        Session s = context.session();
        Map<String, Object> settings = new LinkedHashMap<>();
        settings.put("timeout", com.monindo.protocol.modbus.cli.config.Durations.format(s.timeout()));
        settings.put("retries", s.retries());
        settings.put("registerWrites", SiteProfile.text(s.registerWrites()));
        Target target = s.findTarget().orElse(null);
        return new Look(s.profile().map(SiteProfile::name), target, s.readOnlyReason().orElse(null),
                s.profile().map(SiteProfile::points).orElse(List.of()),
                target == null ? 1 : s.unit(java.util.OptionalInt.empty()).value(), settings);
    }

    /** Reads the profile again: a job can have changed it. */
    synchronized void refresh() {
        look = look(chosen, typed, settings);
    }

    synchronized Place place() {
        boolean lock = start.readOnly() || typed.filter(Typed::readOnly).isPresent();
        if (look.target() == null) {
            return new Place("", "", List.of(), List.of(), List.of(), options(settings), lock, Optional.empty());
        }
        String address = look.target().describe();
        boolean serial = !(look.target() instanceof Target.Tcp);
        List<String> more = new ArrayList<>(options(settings));
        if (verbose) {
            more.add("--verbose");
        }
        if (anomalyReports) {
            more.add("--anomaly-reports");
        }
        return new Place(look.site().orElse(address), address, target(chosen, typed), keys(), look.site()
                .map(s -> List.of("--site=" + s)).orElse(List.of()), more, lock,
                serial ? Optional.of(lines.computeIfAbsent(address, a -> new Line())) : Optional.empty());
    }

    /** The target options of the current target, for a server on its serial line. */
    private List<String> keys() {
        if (chosen.isEmpty() && typed.isEmpty() && !start.targetKeys().isEmpty()) {
            return start.targetKeys();
        }
        if (!(look.target() instanceof Target.Serial s)) {
            return List.of();
        }
        var c = s.settings();
        return List.of("--serial=" + s.port(), "--mode=" + s.mode().name().toLowerCase(java.util.Locale.ROOT),
                "--baud=" + c.baudRate(), "--parity=" + c.parity().name().toLowerCase(java.util.Locale.ROOT),
                "--data-bits=" + c.dataBits(), "--stop-bits=" + c.stopBits(),
                "--half-duplex=" + s.halfDuplex().name().toLowerCase(java.util.Locale.ROOT));
    }

    /**
     * Changes the site and the settings. The settings go back to those of the start, or of the site, when another
     * target is chosen.
     *
     * @throws IllegalArgumentException for a value that is not valid
     * @throws CliException for a site or a value that the command refuses
     */
    synchronized void change(Map<String, Object> given) {
        Optional<String> site = chosen;
        Optional<Typed> device = typed;
        Map<String, String> next = new HashMap<>(settings);
        if (given.containsKey("site")) {
            site = Optional.ofNullable(given.get("site")).map(String::valueOf);
            if (!site.equals(chosen) || device.isPresent()) {
                device = Optional.empty();
                next = new HashMap<>(site.isEmpty() ? start.settings() : Map.of());
            }
        }
        for (String key : SETTINGS) {
            String name = key.equals("register-writes") ? "registerWrites" : key;
            if (given.get(name) != null) {
                next.put(key, String.valueOf(given.get(name)));
            }
        }
        use(site, device, next);
        anomalyReports = given.get("anomalyReports") instanceof Boolean b ? b : anomalyReports;
        verbose = given.get("verbose") instanceof Boolean b ? b : verbose;
    }

    /** Takes a device when its options are valid, and closes the shared clients of the last one. */
    private void use(Optional<String> site, Optional<Typed> device, Map<String, String> with) {
        Look found = look(site, device, with);
        boolean other = !site.equals(chosen) || !device.equals(typed);
        chosen = site;
        typed = device;
        settings = with;
        look = found;
        lines.values().forEach(Line::close);
        if (other) {
            remember();
        }
    }

    /**
     * Works on a device that the person typed, without a site.
     *
     * @param given the arguments of {@link Operations#CONNECT}
     * @throws IllegalArgumentException for an argument that is not valid, or when no address is given
     * @throws CliException for an address or a setting that the command refuses
     */
    synchronized void connect(Map<String, Object> given) {
        List<String> words = CommandLines.of(Operations.CONNECT, given, new CommandLines.Files() {
            @Override
            public CommandLines.Named file(String id, String argument) {
                throw new IllegalArgumentException("no file is needed");
            }

            @Override
            public CommandLines.Named tls(String name) {
                return new CommandLines.Named(certificate(name).toString(), name);
            }

            @Override
            public CommandLines.Named newSet(String name) {
                throw new IllegalArgumentException("no set is needed");
            }

            @Override
            public CommandLines.Named serve(long number) {
                throw new IllegalArgumentException("no configuration is needed");
            }
        }).real();
        // The settings of a start without a target are for the device that comes.
        Map<String, String> next = new HashMap<>(start.target().isEmpty() ? start.settings() : Map.of());
        List<String> target = new ArrayList<>();
        for (String w : words) {
            String key = w.substring(2, w.indexOf('=') < 0 ? w.length() : w.indexOf('='));
            if (SETTINGS.contains(key)) {
                next.put(key, w.substring(key.length() + 3));
            } else if (!key.equals("read-only")) {
                target.add(w);
            }
        }
        if (target.isEmpty()) {
            throw new IllegalArgumentException("give the address of the device");
        }
        Typed device = new Typed(Map.copyOf(given), List.copyOf(target), Boolean.TRUE.equals(given.get("readOnly")));
        if (look(Optional.empty(), Optional.of(device), next).target() == null) {
            throw new IllegalArgumentException("give the address of the device");
        }
        use(Optional.empty(), Optional.of(device), next);
    }

    /** Puts the device first in the list for the next start. A page without that list works too. */
    private void remember() {
        if (look.target() == null) {
            return;
        }
        Map<String, Object> m = new LinkedHashMap<>();
        if (look.site().isPresent()) {
            m.put("name", look.site().get());
            m.put("site", look.site().get());
        } else if (typed.isPresent()) {
            m.put("name", look.target().describe());
            m.put("arguments", typed.get().arguments());
        } else {
            return;
        }
        try {
            memory.add(m);
        } catch (IOException e) {
            // The list is a help only.
        }
    }

    /** The theme that the person chose, or empty. */
    synchronized Optional<String> theme() {
        return memory.theme();
    }

    synchronized void theme(String theme) throws IOException {
        memory.theme(theme);
    }

    /** Forgets the last devices. */
    synchronized void forget() throws IOException {
        memory.forget();
    }

    /** Why changes are refused, or empty. */
    public synchronized Optional<String> lock() {
        return Optional.ofNullable(look.lock());
    }

    /** What the page shows of the target, the settings and the files that it can name. */
    synchronized Map<String, Object> info() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("site", chosen.orElse(null));
        m.put("profile", look.site().orElse(null));
        String address = look.target() == null ? "" : look.target().describe();
        List<String> sites = sites();
        m.put("connected", look.target() != null);
        m.put("start", !start.target().isEmpty());
        m.put("problem", start.problem().orElse(null));
        m.put("typed", typed.map(Typed::arguments).orElse(null));
        m.put("recent", memory.recent().stream().filter(r -> r.get("site") == null || sites.contains(r.get("site")))
                .toList());
        m.put("name", look.target() == null ? "" : look.site().orElse(address));
        m.put("target", address);
        m.put("tls", look.target() instanceof Target.Tcp t && t.tls());
        m.put("serial", look.target() != null && !(look.target() instanceof Target.Tcp));
        m.put("port", look.target() instanceof Target.Serial);
        m.put("unit", look.unit());
        m.put("readOnly", look.lock());
        m.put("sites", sites);
        Map<String, Object> s = new LinkedHashMap<>(look.settings());
        s.put("anomalyReports", anomalyReports);
        s.put("verbose", verbose);
        m.put("settings", s);
        int unit = look.unit();
        m.put("points", look.points().stream().map(p -> point(p, unit)).toList());
        m.put("serveFiles", start.serve().stream().map(CommandLines::name).toList());
        m.put("certificates", List.copyOf(certificates().keySet()));
        return m;
    }

    /** The value of the raw items of a point of the map; empty for a point that the map does not have. */
    synchronized Optional<Object> value(String name, int unit, List<Integer> items) {
        int own = look.unit();
        return look.points().stream().filter(p -> p.name().equals(name)
                && References.unit(p).orElse(own) == unit && !p.table().bits() && p.bit().isEmpty()
                && p.length() == items.size()).findFirst().map(p -> Codec.decode(p, RegisterValues.of(items.stream()
                        .mapToInt(Integer::intValue).toArray())));
    }

    private static Map<String, Object> point(Point p, int unit) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("name", p.name());
        m.put("unit", References.unit(p).orElse(unit));
        m.put("table", p.table().label());
        m.put("address", p.address());
        m.put("type", p.type().label());
        m.put("order", p.wordOrder().name().toLowerCase(java.util.Locale.ROOT));
        m.put("length", p.length());
        m.put("scale", p.scale());
        m.put("offset", p.offset());
        m.put("measure", p.measure().orElse(null));
        m.put("bit", p.bit().isPresent() ? p.bit().getAsInt() : null);
        m.put("writable", p.table().writable() && p.bit().isEmpty());
        return m;
    }

    private List<String> sites() {
        try {
            return new Profiles(Dirs.of(host)).names();
        } catch (IOException e) {
            return List.of();
        }
    }

    /** Closes the shared clients. */
    synchronized void close() {
        lines.values().forEach(Line::close);
    }

    // ---- files that the page names

    private Path sets() {
        return Dirs.of(host).config().resolve("tls");
    }

    /** The sets of certificates by their names in the page, such as {@code plant/server}. */
    Map<String, Path> certificates() {
        Map<String, Path> found = new LinkedHashMap<>();
        start.tls().ifPresent(p -> found.put(START_TLS, p));
        if (Files.isDirectory(sets())) {
            try (Stream<Path> all = Files.walk(sets(), 2)) {
                all.filter(p -> p.toString().endsWith("-tls.yaml")).sorted().limit(200).forEach(p -> {
                    String file = CommandLines.name(p);
                    Path set = Optional.ofNullable(p.getParent()).orElse(p);
                    found.put(CommandLines.name(set) + "/" + file.substring(0, file.length() - "-tls.yaml".length()),
                            p);
                });
            } catch (IOException | java.io.UncheckedIOException e) {
                return found;
            }
        }
        return found;
    }

    Path certificate(String name) {
        return Optional.ofNullable(certificates().get(name)).orElseThrow(() -> new IllegalArgumentException(
                "no certificates with the name " + Text.oneLine(name)));
    }

    Path newSet(String name) {
        if (!SET.matcher(name).matches()) {
            throw new IllegalArgumentException("Name of the set: letters, digits, '.', '-' and '_', at most 64");
        }
        return sets().resolve(name);
    }

    Path serveFile(long number) {
        if (number < 0 || number >= start.serve().size()) {
            throw new IllegalArgumentException("no such configuration: name it with ui --serve-config");
        }
        return start.serve().get((int) number);
    }
}
