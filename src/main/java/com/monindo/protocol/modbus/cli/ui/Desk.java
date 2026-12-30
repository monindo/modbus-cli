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
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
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
     * @param unit the unit of the requests
     * @param number the number of the place: it changes with the target and the settings
     */
    record Place(String name, String address, List<String> target, List<String> targetKeys, List<String> site,
            List<String> settings, boolean readOnly, Optional<Line> line, int unit, long number) {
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
            Map<String, Object> settings, Optional<String> description, Map<Integer, String> devices,
            Map<String, String> own) {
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
    /** Whether the target of the start is in use, when no site is chosen and no device is typed. */
    private boolean atStart;
    /** The settings that still have the value of the start. */
    private Set<String> ofStart;
    private long number = 1;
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
        this.atStart = !start.target().isEmpty();
        this.ofStart = start.settings().keySet();
        this.anomalyReports = anomalyReports;
        this.verbose = verbose;
        this.look = look(chosen, typed, atStart, settings);
        this.memory = new Memory(Dirs.of(host).state());
        remember();
    }

    private List<String> target(Optional<String> site, Optional<Typed> device, boolean first) {
        return site.map(s -> List.of("--site=" + s)).or(() -> device.map(Typed::options))
                .orElse(first ? start.target() : List.of());
    }

    private static List<String> options(Map<String, String> settings) {
        return SETTINGS.stream().filter(settings::containsKey).map(k -> "--" + k + "=" + settings.get(k)).toList();
    }

    private Look look(Optional<String> site, Optional<Typed> device, boolean first, Map<String, String> with) {
        List<String> line = new ArrayList<>(target(site, device, first));
        line.addAll(options(with));
        if (start.readOnly()) {
            line.add("--read-only");
        }
        Look found = Main.look(line, host, Desk::look);
        return found.lock() == null && device.filter(Typed::readOnly).isPresent()
                ? new Look(found.site(), found.target(), "you chose read-only when you connected", found.points(),
                        found.unit(), found.settings(), found.description(), found.devices(), found.own()) : found;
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
                target == null ? 1 : s.unit(java.util.OptionalInt.empty()).value(), settings,
                s.profile().flatMap(SiteProfile::description),
                s.profile().<Map<Integer, String>>map(SiteProfile::devices).orElse(Map.of()),
                s.profile().map(Desk::own).orElse(Map.of()));
    }

    /** The settings that a profile has, as the options write them. */
    private static Map<String, String> own(SiteProfile p) {
        Map<String, String> m = new HashMap<>();
        p.unit().ifPresent(u -> m.put("unit", String.valueOf(u)));
        p.timeout().ifPresent(t -> m.put("timeout", com.monindo.protocol.modbus.cli.config.Durations.format(t)));
        p.retries().ifPresent(r -> m.put("retries", String.valueOf(r)));
        p.registerWrites().ifPresent(w -> m.put("register-writes", SiteProfile.text(w)));
        return m;
    }

    /** Reads the profile again: a job can have changed it. A profile that cannot be used closes the site. */
    synchronized void refresh() {
        Look found;
        try {
            found = look(chosen, typed, atStart, settings);
        } catch (CliException e) {
            if (chosen.isEmpty()) {
                throw e;
            }
            use(Optional.empty(), Optional.empty(), false, Map.of(), Set.of());
            return;
        }
        if (!java.util.Objects.equals(found.target(), look.target()) || !found.unit().equals(look.unit())
                || !java.util.Objects.equals(found.lock(), look.lock())
                || !found.settings().equals(look.settings())) {
            number++;
        }
        look = found;
    }

    /** The number of the place. */
    synchronized long number() {
        return number;
    }

    synchronized Place place() {
        boolean lock = start.readOnly() || typed.filter(Typed::readOnly).isPresent();
        if (look.target() == null) {
            return new Place("", "", List.of(), List.of(), List.of(), options(settings), lock, Optional.empty(),
                    look.unit(), number);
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
        return new Place(look.site().orElse(address), address, target(chosen, typed, atStart), keys(), look.site()
                .map(s -> List.of("--site=" + s)).orElse(List.of()), more, lock,
                serial ? Optional.of(lines.computeIfAbsent(address, a -> new Line())) : Optional.empty(), look.unit(), number);
    }

    /** The target options of the current target, for a server on its serial line. */
    private List<String> keys() {
        if (chosen.isEmpty() && typed.isEmpty() && atStart && !start.targetKeys().isEmpty()) {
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
     * Changes the site and the settings. With {@code site}, the site opens with the settings of its profile; a
     * {@code null} site closes what is open. {@code start} goes back to the target of the start, and {@code profile}
     * drops the settings of the start and of the session.
     *
     * @throws IllegalArgumentException for a value that is not valid
     * @throws CliException for a site or a value that the command refuses
     */
    synchronized void change(Map<String, Object> given) {
        Optional<String> site = chosen;
        Optional<Typed> device = typed;
        boolean first = atStart;
        Map<String, String> next = new HashMap<>(settings);
        Set<String> kept = new HashSet<>(ofStart);
        Map<String, String> own = look.own();
        Map<String, Object> now = new HashMap<>(look.settings());
        now.put("unit", look.unit());
        if (Boolean.TRUE.equals(given.get("start")) && !start.target().isEmpty()) {
            site = Optional.empty();
            device = Optional.empty();
            first = true;
            next = new HashMap<>(start.settings());
            kept = new HashSet<>(next.keySet());
        } else if (given.containsKey("site")) {
            site = Optional.ofNullable(given.get("site")).map(String::valueOf);
            device = Optional.empty();
            first = false;
            next = new HashMap<>();
            kept.clear();
            // Reads the new site first: its settings are the base of the others.
            Look found = look(site, device, first, next);
            own = found.own();
            now = new HashMap<>(found.settings());
            now.put("unit", found.unit());
        } else if (Boolean.TRUE.equals(given.get("profile"))) {
            next.clear();
            kept.clear();
        }
        for (String key : SETTINGS) {
            String name = key.equals("register-writes") ? "registerWrites" : key;
            String value = given.get(name) == null ? null : String.valueOf(given.get(name)).strip();
            if (value == null || value.equals(String.valueOf(now.get(name)))) {
                continue;
            }
            kept.remove(key);
            if (value.equals(own.get(key))) {
                next.remove(key);
            } else {
                next.put(key, value);
            }
        }
        use(site, device, first, next, kept);
        anomalyReports = given.get("anomalyReports") instanceof Boolean b ? b : anomalyReports;
        verbose = given.get("verbose") instanceof Boolean b ? b : verbose;
    }

    /** Takes a device when its options are valid, and closes the shared clients of the last one. */
    private void use(Optional<String> site, Optional<Typed> device, boolean first, Map<String, String> with,
            Set<String> kept) {
        Look found = look(site, device, first, with);
        boolean other = !site.equals(chosen) || !device.equals(typed) || first != atStart;
        chosen = site;
        typed = device;
        atStart = first;
        settings = Map.copyOf(with);
        ofStart = Set.copyOf(kept);
        look = found;
        number++;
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
        if (look(Optional.empty(), Optional.of(device), false, next).target() == null) {
            throw new IllegalArgumentException("give the address of the device");
        }
        use(Optional.empty(), Optional.of(device), false, next, Set.of());
    }

    /** What the memory keeps of the open site or device; empty for a target of the start without a site. */
    private Optional<Map<String, Object>> entry() {
        Map<String, Object> m = new LinkedHashMap<>();
        if (look.site().isPresent()) {
            m.put("name", look.site().get());
            m.put("site", look.site().get());
        } else if (look.target() != null && typed.isPresent()) {
            m.put("name", look.target().describe());
            m.put("arguments", typed.get().arguments());
        }
        return m.isEmpty() ? Optional.empty() : Optional.of(m);
    }

    /** Puts the site or the device first in the list for the next start. A page without that list works too. */
    private void remember() {
        try {
            if (entry().isPresent()) {
                memory.add(entry().get(), host.clock().instant());
            }
        } catch (IOException e) {
            // The list is a help only.
        }
    }

    /** The theme that the person chose, or empty. */
    synchronized Optional<String> theme() {
        return memory.theme();
    }

    /**
     * Keeps what the page gives: {@code theme}, {@code help}, {@code live}, {@code place}.
     *
     * @throws IllegalArgumentException for a value that is not valid
     */
    synchronized void keep(Map<String, Object> given) throws IOException {
        if (given.get("theme") != null) {
            memory.theme(String.valueOf(given.get("theme")));
        }
        if (given.get("help") instanceof Boolean b) {
            memory.help(b);
        }
        if (given.get("live") != null) {
            memory.live(String.valueOf(given.get("live")));
        }
        if (given.get("place") != null && entry().isPresent()) {
            memory.place(entry().get(), String.valueOf(given.get("place")));
        }
    }

    /** Forgets the last sites and devices. */
    synchronized void forget() throws IOException {
        memory.forget();
    }

    /** The saved sites for the chooser: the last ones first, then the others by name. */
    synchronized Map<String, Object> choices() {
        Profiles profiles = new Profiles(Dirs.of(host));
        Map<String, Object> opened = new LinkedHashMap<>();
        memory.recent().stream().filter(r -> r.get("site") != null)
                .forEach(r -> opened.put(String.valueOf(r.get("site")), r.get("opened")));
        List<String> names = new ArrayList<>(sites());
        names.sort(java.util.Comparator.comparingInt((String n) -> {
            int at = List.copyOf(opened.keySet()).indexOf(n);
            return at < 0 ? Integer.MAX_VALUE : at;
        }).thenComparing(n -> n));
        String usual;
        try {
            usual = profiles.defaultSite().orElse(null);
        } catch (CliException e) {
            usual = null;
        }
        String standard = usual;
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("default", standard);
        m.put("sites", names.stream().map(n -> {
            Profiles.Head head = profiles.head(n);
            Map<String, Object> s = new LinkedHashMap<>();
            s.put("name", n);
            s.put("description", head.description().orElse(null));
            s.put("problem", head.problem().orElse(null));
            s.put("default", n.equals(standard));
            s.put("opened", opened.get(n));
            return s;
        }).toList());
        return m;
    }

    /** Why changes are refused, or empty. */
    public synchronized Optional<String> lock() {
        return Optional.ofNullable(look.lock());
    }

    /** What the page shows of the target, the settings and the files that it can name. */
    synchronized Map<String, Object> info() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("site", look.site().orElse(null));
        m.put("profile", look.site().orElse(null));
        String address = look.target() == null ? "" : look.target().describe();
        List<String> sites = sites();
        m.put("connected", look.target() != null);
        m.put("start", !start.target().isEmpty());
        m.put("atStart", atStart);
        m.put("place", number);
        m.put("description", look.description().orElse(null));
        Map<String, Object> names = new LinkedHashMap<>();
        look.devices().forEach((u, n) -> names.put(String.valueOf(u), n));
        m.put("devices", names);
        Map<String, Object> from = new LinkedHashMap<>();
        for (String key : SETTINGS) {
            from.put(key.equals("register-writes") ? "registerWrites" : key, ofStart.contains(key) ? "start"
                    : settings.containsKey(key) ? "session" : look.own().containsKey(key) ? "profile" : "default");
        }
        m.put("origins", from);
        m.put("own", look.own());
        m.put("profileFile", look.site().map(n -> new Profiles(Dirs.of(host)).file(n).toString()).orElse(null));
        Map<String, Object> kept = new LinkedHashMap<>();
        kept.put("file", memory.file().toString());
        kept.put("problem", memory.problem().orElse(null));
        kept.put("help", memory.help());
        kept.put("live", memory.live().orElse(null));
        kept.put("lastSite", memory.lastSite().filter(sites()::contains).orElse(null));
        kept.put("place", entry().flatMap(memory::place).orElse(null));
        m.put("memory", kept);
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
