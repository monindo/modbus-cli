package com.monindo.protocol.modbus.cli.command;

import com.monindo.protocol.modbus.cli.point.References;
import com.monindo.protocol.modbus.cli.CliException;
import com.monindo.protocol.modbus.cli.Context;
import com.monindo.protocol.modbus.cli.ExitCode;
import com.monindo.protocol.modbus.cli.config.Limits;
import com.monindo.protocol.modbus.cli.config.Profiles;
import com.monindo.protocol.modbus.cli.config.SecureFiles;
import com.monindo.protocol.modbus.cli.output.OutputFormat;
import com.monindo.protocol.modbus.cli.output.Table;
import com.monindo.protocol.modbus.cli.output.Text;
import com.monindo.protocol.modbus.points.Point;
import com.monindo.protocol.modbus.cli.point.PointCsv;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.concurrent.Callable;
import picocli.CommandLine.Command;
import picocli.CommandLine.Mixin;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;
import picocli.CommandLine.Spec;

/** {@code modbus map}: point maps as CSV files. */
@Command(name = "map", synopsisSubcommandLabel = "COMMAND", description = "Check, compare, import and export point "
        + "maps in CSV.")
public final class MapCommand implements Callable<Integer> {

    @Spec
    private CommandSpec spec;

    @Mixin
    private HelpOption help;

    /** Makes the command. */
    public MapCommand(Context context) {
    }

    @Override
    public Integer call() {
        spec.commandLine().usage(spec.commandLine().getErr());
        return ExitCode.USAGE.code();
    }

    private static PointCsv.Result read(Context context, String file) {
        Path path = context.host().directory().resolve(file);
        try {
            return PointCsv.read(SecureFiles.read(path, Limits.MAX_CONFIG_BYTES));
        } catch (IOException e) {
            throw new CliException(ExitCode.USAGE, Text.escape(file) + ": cannot be read: " + SecureFiles.reason(e));
        }
    }

    private static List<String> overlaps(List<Point> points) {
        List<String> out = new ArrayList<>();
        List<Point> sorted = points.stream().sorted(java.util.Comparator
                .comparingInt((Point p) -> References.unit(p).orElse(-1)).thenComparing(Point::table)
                .thenComparingInt(Point::address)).toList();
        for (int i = 1; i < sorted.size(); i++) {
            Point a = sorted.get(i - 1);
            Point b = sorted.get(i);
            if (a.unit().equals(b.unit()) && a.table() == b.table() && b.address() < a.address() + a.length()) {
                out.add("'" + a.name() + "' and '" + b.name() + "' share items at " + References.of(b));
            }
        }
        return out;
    }

    /** {@code modbus map check}. */
    @Command(name = "check", description = "Read a point map and list each problem with its line, and the points that "
            + "share items.")
    public static final class Check extends BaseCommand {

        @Parameters(paramLabel = "FILE", description = "The CSV file.")
        private String file;

        private static final Pattern LINE = Pattern.compile("line ([0-9]{1,7}): (.*)", Pattern.DOTALL);

        /** Makes the command. */
        public Check(Context context) {
            super(context, "map check");
        }

        @Override
        public String schema() {
            return "modbus-cli/map-check/2";
        }

        /** The line of a problem and what is wrong there; the library starts the text with the line. */
        private static Map<String, Object> problem(String text) {
            Matcher m = LINE.matcher(text);
            boolean found = m.matches();
            Map<String, Object> p = new LinkedHashMap<>();
            p.put("line", found ? Integer.valueOf(m.group(1)) : null);
            p.put("message", found ? m.group(2) : text);
            return p;
        }

        @Override
        public Integer call() {
            OutputFormat format = format();
            PointCsv.Result r = read(context, file);
            List<String> warnings = overlaps(r.points());
            if (format == OutputFormat.TABLE) {
                r.problems().forEach(p -> context.println("error: " + Text.oneLine(p)));
                warnings.forEach(w -> context.println("warning: " + Text.oneLine(w)));
                context.println(r.points().size() + " points, " + r.problems().size() + " errors, " + warnings.size()
                        + " warnings");
            } else {
                Map<String, Object> doc = document();
                doc.put("points", r.points().size());
                doc.put("errors", r.problems().stream().map(Check::problem).toList());
                doc.put("warnings", warnings);
                json(doc);
            }
            return r.problems().isEmpty() && warnings.isEmpty() ? ExitCode.SUCCESS.code() : ExitCode.PARTIAL.code();
        }
    }

    /** {@code modbus map diff}. */
    @Command(name = "diff", description = "Compare two point maps: points added, removed or changed.")
    public static final class Diff extends BaseCommand {

        @Parameters(index = "0", paramLabel = "OLD")
        private String a;

        @Parameters(index = "1", paramLabel = "NEW")
        private String b;

        /** Makes the command. */
        public Diff(Context context) {
            super(context, "map diff");
        }

        private Map<String, Point> points(String file) {
            PointCsv.Result r = read(context, file);
            if (!r.problems().isEmpty()) {
                throw new CliException(ExitCode.USAGE, Text.escape(file) + " has errors: run 'modbus map check'");
            }
            Map<String, Point> m = new LinkedHashMap<>();
            r.points().forEach(p -> m.put(p.name(), p));
            return m;
        }

        @Override
        public Integer call() {
            OutputFormat format = format();
            Map<String, Point> old = points(a);
            Map<String, Point> now = points(b);
            List<String> added = now.keySet().stream().filter(n -> !old.containsKey(n)).toList();
            List<String> removed = old.keySet().stream().filter(n -> !now.containsKey(n)).toList();
            List<String> changed = now.keySet().stream()
                    .filter(n -> old.containsKey(n) && !old.get(n).equals(now.get(n))).toList();
            if (format == OutputFormat.TABLE) {
                Table t = new Table("CHANGE", "POINT", "ADDRESS");
                added.forEach(n -> t.row("added", n, References.of(now.get(n))));
                removed.forEach(n -> t.row("removed", n, References.of(old.get(n))));
                changed.forEach(n -> t.row("changed", n, References.of(now.get(n))));
                context.print(t.render());
            } else {
                Map<String, Object> doc = document();
                doc.put("added", added);
                doc.put("removed", removed);
                doc.put("changed", changed);
                json(doc);
            }
            return ExitCode.SUCCESS.code();
        }
    }

    /** {@code modbus map import}. */
    @Command(name = "import", description = "Check a point map and add it to a site profile. It replaces the map that "
            + "an earlier import gave.")
    public static final class Import extends BaseCommand {

        @Parameters(paramLabel = "FILE", description = "The CSV file.")
        private String file;

        /** Makes the command. */
        public Import(Context context) {
            super(context, "map import");
        }

        @Override
        public Integer call() {
            format();
            var profile = context.session().profile().orElseThrow(() -> new CliException(ExitCode.USAGE,
                    "map import needs a site: give --site, or 'modbus site use'"));
            PointCsv.Result r = read(context, file);
            if (!r.problems().isEmpty()) {
                throw new CliException(ExitCode.USAGE, Text.escape(file) + ": " + Text.oneLine(r.problems().get(0))
                        + " ('modbus map check' lists all)");
            }
            Path target = new Profiles(context.session().dirs()).pointsFile(profile.name());
            try {
                SecureFiles.write(target, PointCsv.write(r.points()));
            } catch (IOException e) {
                throw new CliException(ExitCode.INTERNAL, target + ": cannot be written: " + SecureFiles.reason(e));
            }
            if (format() == OutputFormat.TABLE) {
                context.println(r.points().size() + " points imported into the site " + profile.name());
            } else {
                Map<String, Object> doc = document();
                doc.put("site", profile.name());
                doc.put("points", r.points().size());
                doc.put("file", target.toString());
                json(doc);
            }
            return ExitCode.SUCCESS.code();
        }
    }

    /** {@code modbus map export}. */
    @Command(name = "export", description = "Write the point map of the site profile as CSV.")
    public static final class Export extends BaseCommand {

        @Option(names = "--file", paramLabel = "FILE", description = "Write a new file in place of standard output.")
        private String file;

        /** Makes the command. */
        public Export(Context context) {
            super(context, "map export");
        }

        @Override
        public List<OutputFormat> outputs() {
            return List.of(OutputFormat.CSV);
        }

        @Override
        public Integer call() {
            format();
            List<Point> points = Points.map(context);
            if (points.isEmpty()) {
                throw new CliException(ExitCode.USAGE, "no point map: give a site profile that has one");
            }
            String csv = PointCsv.write(points);
            if (file == null) {
                context.print(csv);
                return ExitCode.SUCCESS.code();
            }
            Path path = context.host().directory().resolve(file);
            try {
                Files.writeString(path, csv, java.nio.file.StandardOpenOption.CREATE_NEW);
            } catch (java.nio.file.FileAlreadyExistsException e) {
                throw new CliException(ExitCode.REFUSED, Text.escape(file) + " exists: it is not replaced");
            } catch (IOException e) {
                throw new CliException(ExitCode.INTERNAL, Text.escape(file) + ": cannot be written: "
                        + SecureFiles.reason(e));
            }
            return ExitCode.SUCCESS.code();
        }
    }
}
