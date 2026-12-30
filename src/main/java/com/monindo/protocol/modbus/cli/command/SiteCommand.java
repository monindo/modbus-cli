package com.monindo.protocol.modbus.cli.command;

import com.monindo.protocol.modbus.cli.CliException;
import com.monindo.protocol.modbus.cli.Context;
import com.monindo.protocol.modbus.cli.ExitCode;
import com.monindo.protocol.modbus.cli.RootCommand;
import com.monindo.protocol.modbus.cli.config.Dirs;
import com.monindo.protocol.modbus.cli.config.Durations;
import com.monindo.protocol.modbus.cli.config.Limits;
import com.monindo.protocol.modbus.cli.config.ProfileText;
import com.monindo.protocol.modbus.cli.config.Profiles;
import com.monindo.protocol.modbus.cli.config.SecureFiles;
import com.monindo.protocol.modbus.cli.config.SiteProfile;
import com.monindo.protocol.modbus.cli.config.Target;
import com.monindo.protocol.modbus.cli.config.Targets;
import com.monindo.protocol.modbus.cli.json.Json;
import com.monindo.protocol.modbus.cli.output.OutputFormat;
import com.monindo.protocol.modbus.cli.output.Table;
import com.monindo.protocol.modbus.cli.output.Text;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.stream.Collectors;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;

/** {@code modbus site}: the site profiles. */
@Command(name = "site", description = "Manage the site profiles: the target, the safety settings and "
        + "the point map of a site, in a YAML file of the configuration directory.")
public final class SiteCommand extends BaseCommand {

    /** The schema of the JSON output of {@code add}, {@code use} and {@code remove}. */
    public static final String SCHEMA = "modbus-cli/site/1";
    /** The schema of the JSON output of {@code site list}. */
    public static final String LIST_SCHEMA = "modbus-cli/site-list/1";
    /** The schema of the JSON output of {@code site show}. */
    public static final String SHOW_SCHEMA = "modbus-cli/site-show/1";

    private static final List<OutputFormat> OUTPUTS = List.of(OutputFormat.TABLE, OutputFormat.JSON);

    /**
     * Makes the command.
     *
     * @param context the run
     */
    public SiteCommand(Context context) {
        super(context);
    }

    @Override
    public List<OutputFormat> outputs() {
        return List.of();
    }

    @Override
    public String schema() {
        return null;
    }

    @Override
    public Integer call() {
        throw new CliException(ExitCode.USAGE, "modbus site needs a command: add, set, list, show, use or remove");
    }

    private static Profiles profiles(Context context) {
        return new Profiles(Dirs.of(context.host()));
    }

    /** Refuses a change of a read-only profile: only an edit of its file removes the lock. */
    private static void refuseReadOnly(Profiles profiles, String name, String what) {
        SiteProfile p;
        try {
            p = profiles.load(name);
        } catch (CliException e) {
            return;
        }
        if (p.readOnly()) {
            throw new CliException(ExitCode.REFUSED, "the site profile '" + name + "' is read-only: " + what + " is "
                    + "refused; only an edit of " + profiles.file(name) + " changes it");
        }
    }

    private static void done(Context context, OutputFormat format, String action, String name, Path file,
            String message) {
        if (format == OutputFormat.JSON) {
            Map<String, Object> doc = new LinkedHashMap<>();
            doc.put("schema", SCHEMA);
            doc.put("action", action);
            doc.put("site", name);
            doc.put("file", file == null ? null : file.toString());
            context.println(Json.write(doc, true));
        } else {
            context.println(message);
        }
    }

    /** A JSON string is a YAML string. */
    private static String quote(String value) {
        return Json.write(value, false);
    }

    private static void checkDescription(String text) {
        String problem = SiteProfile.descriptionProblem(text);
        if (problem != null) {
            throw new CliException(ExitCode.USAGE, "--" + problem);
        }
    }

    /** {@code modbus site add}. */
    @Command(name = "add", description = "Write a site profile from the global options given with it: the target, "
            + "--unit, --tls-files, --timeout, --retries, --register-writes and --read-only. The file has mode 0600. A read-only profile "
            + "is never written over. Add points with 'modbus map import'.")
    public static final class Add extends BaseCommand {

        @Parameters(index = "0", paramLabel = "NAME",
                description = "The name of the site: letters, digits, '.', '-' and '_', at most 64 characters.")
        private String name;

        @Option(names = "--force", description = "Write over the profile when it exists and is not read-only.")
        private boolean force;

        @Option(names = "--description", paramLabel = "TEXT", description = "One line on the site, at most 200 "
                + "characters.")
        private String description;

        /**
         * Makes the command.
         *
         * @param context the run
         */
        public Add(Context context) {
            super(context);
        }

        @Override
        public String schema() {
            return SCHEMA;
        }

        @Override
        public Integer call() throws IOException {
            OutputFormat format = context.format("site add", OUTPUTS);
            Profiles profiles = profiles(context);
            Path file = profiles.file(name);
            if (Files.exists(file)) {
                refuseReadOnly(profiles, name, "writing over it");
                if (!force) {
                    throw new CliException(ExitCode.USAGE, "the site profile '" + name + "' exists: give --force to "
                            + "write over it");
                }
            }
            if (description != null) {
                checkDescription(description);
            }
            String text = text(context.options());
            SiteProfile.parse(name, text, file.toString());
            SecureFiles.write(file, text);
            done(context, format, "add", name, file, "site '" + name + "' written to " + file
                    + (profiles.defaultSite().isEmpty() ? ". Make it the default: modbus site use " + name : ""));
            return ExitCode.SUCCESS.code();
        }

        private String text(RootCommand o) {
            Map<String, String> keys = o.targetKeys();
            StringBuilder y = new StringBuilder();
            if (description != null) {
                y.append("description: ").append(quote(description)).append('\n');
            }
            if (!keys.isEmpty()) {
                Targets.of(keys, "--");
                y.append("target:\n");
                keys.forEach((k, v) -> y.append("  ").append(k).append(": ").append(quote(v)).append('\n'));
            }
            if (o.unit() != null) {
                y.append("unit: ").append(o.unit()).append('\n');
            }
            if (o.tlsFiles() != null) {
                SiteProfile.TlsFiles tls = context.session().tlsFiles();
                y.append("tls:\n  certificate: ").append(absolute(tls.certificate()))
                        .append("\n  key: ").append(absolute(tls.key())).append("\n  ca:\n");
                tls.ca().forEach(p -> y.append("    - ").append(absolute(p)).append('\n'));
                y.append("  verify-hostname: ").append(tls.verifyHostname()).append('\n');
            }
            if (o.readOnly()) {
                y.append("read-only: true\n");
            }
            if (o.timeout() != null || o.retries() != null) {
                y.append("timeouts:\n");
                if (o.timeout() != null) {
                    y.append("  request: ").append(Durations.format(context.session().timeout())).append('\n');
                }
                if (o.retries() != null) {
                    y.append("  retries: ").append(context.session().retries()).append('\n');
                }
            }
            if (o.registerWrites() != null) {
                y.append("register-writes: ").append(SiteProfile.text(context.session().registerWrites())).append('\n');
            }
            return y.isEmpty() ? "{}\n" : y.toString();
        }

        private static String absolute(Path path) {
            return quote(path.toAbsolutePath().toString());
        }

    }

    /** {@code modbus site set}. */
    @Command(name = "set", description = "Change the settings of a site profile from the global options given with it: "
            + "--unit, --timeout, --retries and --register-writes, or its description and the names of its units. The "
            + "rest of the file stays, with its comments. A read-only profile is not changed.")
    public static final class Change extends BaseCommand {

        @Parameters(index = "0", paramLabel = "NAME", description = "The name of the site.")
        private String name;

        @Option(names = "--description", paramLabel = "TEXT", description = "One line on the site, at most 200 "
                + "characters. An empty text removes it.")
        private String description;

        @Option(names = "--device", paramLabel = "UNIT=NAME", description = "The name of a unit behind the address of "
                + "the site, such as 2=meter. An empty name removes it. Can be repeated.")
        private List<String> devices = new ArrayList<>();

        /**
         * Makes the command.
         *
         * @param context the run
         */
        public Change(Context context) {
            super(context);
        }

        @Override
        public List<OutputFormat> outputs() {
            return OUTPUTS;
        }

        @Override
        public String schema() {
            return SCHEMA;
        }

        @Override
        public Integer call() throws IOException {
            OutputFormat format = context.format("site set", OUTPUTS);
            RootCommand o = context.options();
            if (!o.targetKeys().isEmpty() || o.tlsFiles() != null || o.readOnly()) {
                throw new CliException(ExitCode.USAGE, "site set changes --unit, --timeout, --retries and "
                        + "--register-writes only: use 'modbus site add --force' for another target");
            }
            if (o.unit() == null && o.timeout() == null && o.retries() == null && o.registerWrites() == null
                    && description == null && devices.isEmpty()) {
                throw new CliException(ExitCode.USAGE, "site set needs --unit, --timeout, --retries, "
                        + "--register-writes, --description or --device");
            }
            Profiles profiles = profiles(context);
            Path file = profiles.file(name);
            profiles.load(name);
            refuseReadOnly(profiles, name, "a change");
            String before = SecureFiles.read(file, Limits.MAX_CONFIG_BYTES);
            // The profile of the file alone: the imported point map is in another file.
            SiteProfile old = SiteProfile.parse(name, before, file.toString());
            Optional<String> about = old.description();
            if (description != null) {
                if (!description.isEmpty()) {
                    checkDescription(description);
                }
                about = Optional.of(description).filter(d -> !d.isEmpty());
            }
            SortedMap<Integer, String> units = named(old.devices());
            SiteProfile wanted = new SiteProfile(name, old.target(),
                    o.unit() == null ? old.unit() : OptionalInt.of(o.unit()), old.tls(), false,
                    o.timeout() == null ? old.timeout() : Optional.of(context.session().timeout()),
                    o.retries() == null ? old.retries() : OptionalInt.of(context.session().retries()),
                    o.registerWrites() == null ? old.registerWrites() : Optional.of(context.session()
                            .registerWrites()), old.points(), old.agentWrites(), old.file(), about, units);
            String text = before;
            if (o.unit() != null) {
                text = ProfileText.with(text, "unit", String.valueOf(o.unit()));
            }
            if (o.timeout() != null || o.retries() != null) {
                List<String> both = new ArrayList<>();
                wanted.timeout().ifPresent(t -> both.add("request: " + Durations.format(t)));
                wanted.retries().ifPresent(r -> both.add("retries: " + r));
                text = ProfileText.with(text, "timeouts", "{" + String.join(", ", both) + "}");
            }
            if (o.registerWrites() != null) {
                text = ProfileText.with(text, "register-writes", SiteProfile.text(wanted.registerWrites()
                        .orElseThrow()));
            }
            if (description != null) {
                text = about.isEmpty() ? ProfileText.without(text, "description")
                        : ProfileText.with(text, "description", quote(about.get()));
            }
            if (!devices.isEmpty()) {
                text = units.isEmpty() ? ProfileText.without(text, "devices")
                        : ProfileText.with(text, "devices", units.entrySet().stream()
                                .map(d -> quote(String.valueOf(d.getKey())) + ": " + quote(d.getValue()))
                                .collect(Collectors.joining(", ", "{", "}")));
            }
            if (!ProfileText.same(wanted, name, text)) {
                throw new CliException(ExitCode.USAGE, "the form of " + file + " is not one that this command can "
                        + "change: edit the file. Nothing was changed");
            }
            if (!SecureFiles.read(file, Limits.MAX_CONFIG_BYTES).equals(before)) {
                throw new CliException(ExitCode.USAGE, "another program changed " + file + " now: run the command "
                        + "again. Nothing was changed");
            }
            SecureFiles.write(file, text);
            done(context, format, "set", name, file, "site '" + name + "' changed in " + file);
            return ExitCode.SUCCESS.code();
        }

        /** The names of the units after the options {@code --device}. */
        private SortedMap<Integer, String> named(SortedMap<Integer, String> old) {
            SortedMap<Integer, String> all = new TreeMap<>(old);
            for (String d : devices) {
                int at = d.indexOf('=');
                try {
                    if (at < 0) {
                        throw new IllegalArgumentException("UNIT=NAME");
                    }
                    if (at == d.length() - 1 && d.substring(0, at).matches("[0-9]{1,3}")) {
                        all.remove(Integer.valueOf(d.substring(0, at)));
                    } else {
                        SiteProfile.device(all, d.substring(0, at), d.substring(at + 1));
                    }
                } catch (IllegalArgumentException e) {
                    throw new CliException(ExitCode.USAGE, "--device: " + e.getMessage());
                }
            }
            return all;
        }
    }

    /** {@code modbus site list}. */
    @Command(name = "list", description = "List the site profiles, and the default site.")
    public static final class ListSites extends BaseCommand {

        /**
         * Makes the command.
         *
         * @param context the run
         */
        public ListSites(Context context) {
            super(context);
        }

        @Override
        public List<OutputFormat> outputs() {
            return OUTPUTS;
        }

        @Override
        public String schema() {
            return LIST_SCHEMA;
        }

        @Override
        public Integer call() throws IOException {
            OutputFormat format = context.format("site list", OUTPUTS);
            Profiles profiles = profiles(context);
            List<String> names = profiles.names();
            Optional<String> chosen = profiles.defaultSite();
            if (format == OutputFormat.JSON) {
                List<Object> sites = new ArrayList<>();
                for (String n : names) {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("name", n);
                    m.put("default", chosen.filter(n::equals).isPresent());
                    m.put("file", profiles.file(n).toString());
                    // One profile that is not valid does not hide the others.
                    try {
                        SiteProfile p = profiles.load(n);
                        m.put("description", p.description().orElse(null));
                        m.put("target", p.target().map(Target::describe).orElse(null));
                        m.put("readOnly", p.readOnly());
                    } catch (CliException e) {
                        m.put("problem", Text.oneLine(e.getMessage()));
                    }
                    sites.add(m);
                }
                Map<String, Object> doc = new LinkedHashMap<>();
                doc.put("schema", LIST_SCHEMA);
                doc.put("default", chosen.orElse(null));
                doc.put("sites", sites);
                context.println(Json.write(doc, true));
            } else {
                Table t = new Table("SITE", "DEFAULT", "DESCRIPTION", "FILE");
                for (String n : names) {
                    t.row(n, chosen.filter(n::equals).isPresent() ? "yes" : "", description(profiles, n),
                            profiles.file(n));
                }
                context.print(t.render());
                if (names.isEmpty()) {
                    context.note("no site profile: 'modbus site add <name> --tcp <host>' makes one");
                }
            }
            return ExitCode.SUCCESS.code();
        }

        private static String description(Profiles profiles, String name) {
            try {
                return profiles.load(name).description().orElse("");
            } catch (CliException e) {
                return "not valid: 'modbus site show " + name + "' says why";
            }
        }
    }

    /** {@code modbus site show}. */
    @Command(name = "show", description = "Show the settings of a site profile: the default site when no name is "
            + "given.")
    public static final class Show extends BaseCommand {

        @Parameters(index = "0", arity = "0..1", paramLabel = "NAME", description = "The name of the site.")
        private String name;

        /**
         * Makes the command.
         *
         * @param context the run
         */
        public Show(Context context) {
            super(context);
        }

        @Override
        public List<OutputFormat> outputs() {
            return OUTPUTS;
        }

        @Override
        public String schema() {
            return SHOW_SCHEMA;
        }

        @Override
        public Integer call() {
            OutputFormat format = context.format("site show", OUTPUTS);
            Profiles profiles = profiles(context);
            String n = Optional.ofNullable(name).or(profiles::defaultSite).orElseThrow(() -> new CliException(
                    ExitCode.USAGE, "give the name of the site: there is no default site"));
            SiteProfile p = profiles.load(n);
            Map<String, Object> doc = new LinkedHashMap<>();
            doc.put("schema", SHOW_SCHEMA);
            doc.put("name", n);
            doc.put("file", profiles.file(n).toString());
            doc.put("default", profiles.defaultSite().filter(n::equals).isPresent());
            doc.put("description", p.description().orElse(null));
            doc.put("readOnly", p.readOnly());
            doc.put("target", p.target().map(Target::describe).orElse(null));
            doc.put("unit", p.unit().isPresent() ? p.unit().getAsInt() : null);
            Map<String, Object> names = new LinkedHashMap<>();
            p.devices().forEach((u, d) -> names.put(String.valueOf(u), d));
            doc.put("devices", names.isEmpty() ? null : names);
            doc.put("tls", p.tls().map(t -> {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("certificate", t.certificate().toString());
                m.put("key", t.key().toString());
                m.put("ca", t.ca().stream().map(Path::toString).toList());
                m.put("verifyHostname", t.verifyHostname());
                return m;
            }).orElse(null));
            doc.put("timeout", p.timeout().map(Durations::format).orElse(null));
            doc.put("retries", p.retries().isPresent() ? p.retries().getAsInt() : null);
            doc.put("registerWrites", p.registerWrites().map(SiteProfile::text).orElse(null));
            doc.put("points", p.points().size());
            doc.put("agentWritable", p.agentWrites().stream().map(SiteProfile.WriteGrant::point).toList());
            if (format == OutputFormat.JSON) {
                context.println(Json.write(doc, true));
            } else {
                Table t = new Table("SETTING", "VALUE");
                flatten("", doc, t);
                context.print(t.render());
            }
            return ExitCode.SUCCESS.code();
        }

        private static void flatten(String prefix, Map<?, ?> map, Table t) {
            for (Map.Entry<?, ?> e : map.entrySet()) {
                String key = prefix + e.getKey();
                if (key.equals("schema") || e.getValue() == null) {
                    continue;
                }
                if (e.getValue() instanceof Map<?, ?> m) {
                    flatten(key + ".", m, t);
                } else {
                    t.row(key, e.getValue());
                }
            }
        }
    }

    /** {@code modbus site use}. */
    @Command(name = "use", description = "Make a site the default: the commands use it when --site and MODBUS_SITE "
            + "are not given. --none removes the default.")
    public static final class Use extends BaseCommand {

        @Parameters(index = "0", arity = "0..1", paramLabel = "NAME", description = "The name of the site.")
        private String name;

        @Option(names = "--none", description = "Use no site by default.")
        private boolean none;

        /**
         * Makes the command.
         *
         * @param context the run
         */
        public Use(Context context) {
            super(context);
        }

        @Override
        public List<OutputFormat> outputs() {
            return OUTPUTS;
        }

        @Override
        public String schema() {
            return SCHEMA;
        }

        @Override
        public Integer call() throws IOException {
            OutputFormat format = context.format("site use", OUTPUTS);
            Profiles profiles = profiles(context);
            if (none == (name != null)) {
                throw new CliException(ExitCode.USAGE, "site use needs the name of a site, or --none");
            }
            if (none) {
                profiles.setDefault(Optional.empty());
                done(context, format, "use", null, null, "there is no default site now");
                return ExitCode.SUCCESS.code();
            }
            profiles.load(name);
            profiles.setDefault(Optional.of(name));
            done(context, format, "use", name, profiles.file(name), "site '" + name + "' is the default");
            return ExitCode.SUCCESS.code();
        }
    }

    /** {@code modbus site remove}. */
    @Command(name = "remove", description = "Delete a site profile. A read-only profile is not deleted: only an edit "
            + "of its file removes the lock.")
    public static final class Remove extends BaseCommand {

        @Parameters(index = "0", paramLabel = "NAME", description = "The name of the site.")
        private String name;

        /**
         * Makes the command.
         *
         * @param context the run
         */
        public Remove(Context context) {
            super(context);
        }

        @Override
        public List<OutputFormat> outputs() {
            return OUTPUTS;
        }

        @Override
        public String schema() {
            return SCHEMA;
        }

        @Override
        public Integer call() throws IOException {
            OutputFormat format = context.format("site remove", OUTPUTS);
            Profiles profiles = profiles(context);
            Path file = profiles.file(name);
            if (!Files.exists(file)) {
                throw new CliException(ExitCode.USAGE, "no site profile '" + name + "'");
            }
            refuseReadOnly(profiles, name, "deleting it");
            Files.delete(file);
            boolean wasDefault = profiles.defaultSite().filter(name::equals).isPresent();
            if (wasDefault) {
                profiles.setDefault(Optional.empty());
            }
            done(context, format, "remove", name, file, "site '" + name + "' deleted"
                    + (wasDefault ? "; there is no default site now" : ""));
            return ExitCode.SUCCESS.code();
        }
    }
}
