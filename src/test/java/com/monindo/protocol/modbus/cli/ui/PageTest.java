package com.monindo.protocol.modbus.cli.ui;

import static org.assertj.core.api.Assertions.assertThat;

import com.monindo.protocol.modbus.cli.CliRun;
import com.monindo.protocol.modbus.cli.Host;
import com.monindo.protocol.modbus.cli.json.JsonReader;
import com.monindo.protocol.modbus.cli.output.Brand;
import com.monindo.protocol.modbus.cli.output.Html;
import com.monindo.protocol.modbus.cli.ui.Operations.Arg;
import com.monindo.protocol.modbus.cli.ui.Operations.Operation;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/** The files of the page: the third-party files, the coverage of the commands, the brand and the forbidden constructs. */
class PageTest {

    private static final Path ROOT = Path.of("src/main/resources/com/monindo/protocol/modbus/cli/ui");

    private static Map<String, Object> json(String name) throws Exception {
        return JsonReader.readObject(Files.readString(ROOT.resolve(name)));
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> map(Object o) {
        return (Map<String, Object>) o;
    }

    private static List<?> list(Object o) {
        return (List<?>) o;
    }

    /** The files that this project wrote. */
    private static Map<String, String> own() throws IOException {
        Map<String, String> found = new HashMap<>();
        try (Stream<Path> all = Files.walk(ROOT)) {
            for (Path p : all.filter(Files::isRegularFile).toList()) {
                String name = ROOT.relativize(p).toString().replace('\\', '/');
                if (!name.startsWith("vendor/")) {
                    found.put(name, Files.readString(p));
                }
            }
        }
        return found;
    }

    @Test
    void theThirdPartyFilesAreThoseOfTheManifest() throws Exception {
        Set<String> named = new HashSet<>();
        for (Object c : list(json("vendor/components.cdx.json").get("components"))) {
            Map<String, Object> component = map(c);
            assertThat(component.get("purl")).asString().endsWith("@" + component.get("version"));
            assertThat(component).containsKeys("licenses", "externalReferences");
            for (Object f : component.get("components") instanceof List<?> l ? l : List.of()) {
                String name = String.valueOf(map(f).get("name"));
                named.add(name);
                byte[] digest = MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(ROOT.resolve(name)));
                assertThat(HexFormat.of().formatHex(digest)).as(name)
                        .isEqualTo(map(list(map(f).get("hashes")).get(0)).get("content"));
            }
        }
        try (Stream<Path> all = Files.list(ROOT.resolve("vendor"))) {
            assertThat(all.map(p -> "vendor/" + p.getFileName()).filter(n -> !n.endsWith("components.cdx.json")))
                    .containsExactlyInAnyOrderElementsOf(named);
        }
        assertThat(Files.readString(Path.of("NOTICE"))).contains("Vue", "Vuetify", "Material Design Icons");
        assertThat(Path.of("licenses/Vue-MIT.txt")).exists();
        assertThat(Path.of("licenses/Vuetify-MIT.txt")).exists();
    }

    @Test
    void theServerKnowsEachFileOfThePage() throws Exception {
        Set<String> served = new TreeSet<>(Files.readAllLines(ROOT.resolve("files.txt")));
        try (Stream<Path> all = Files.walk(ROOT)) {
            assertThat(all.map(p -> ROOT.relativize(p).toString().replace('\\', '/'))
                    .filter(n -> n.matches(".*\\.(js|css|svg|html)"))).containsExactlyInAnyOrderElementsOf(served);
        }
        Pattern imports = Pattern.compile("(?m)^import .* from '(\\.\\.?/[^']+)';$");
        for (Map.Entry<String, String> f : own().entrySet()) {
            Matcher m = imports.matcher(f.getValue());
            while (m.find()) {
                String target = Path.of(f.getKey()).resolveSibling(m.group(1)).normalize().toString()
                        .replace('\\', '/');
                assertThat(served.contains(target) || target.equals("brand.js")).as(f.getKey() + ": " + target)
                        .isTrue();
            }
        }
    }

    // ---- coverage

    private static void walk(Map<String, Object> command, Map<String, Map<String, Object>> into) {
        List<?> below = list(command.get("commands"));
        if (below.isEmpty()) {
            into.put(String.valueOf(command.get("path")).substring("modbus ".length()), command);
        }
        below.forEach(c -> walk(map(c), into));
    }

    /** The options and arguments of a command, and the global options apart. */
    private static List<List<String>> names(Map<String, Object> command, boolean global) {
        List<List<String>> found = new ArrayList<>();
        for (Object o : list(command.get("options"))) {
            if (Boolean.TRUE.equals(map(o).get("global")) == global) {
                found.add(list(map(o).get("names")).stream().map(String::valueOf).toList());
            }
        }
        return found;
    }

    @Test
    void eachCommandAndOptionIsInAViewOrAnException() throws Exception {
        CliRun run = CliRun.of(Host.system(), "describe");
        Map<String, Object> program = JsonReader.readObject(run.out());
        Map<String, Map<String, Object>> commands = new HashMap<>();
        walk(program, commands);
        Map<String, Object> table = json("coverage.json");
        Map<String, Object> covered = map(table.get("commands"));
        Set<String> exceptions = new TreeSet<>();
        for (Object e : list(table.get("exceptions"))) {
            assertThat(map(e).get("reason")).asString().isNotBlank();
            exceptions.add((map(e).containsKey("command") ? map(e).get("command") + " " : "")
                    + map(e).getOrDefault("option", ""));
        }
        // The exceptions that the maintainer approved. A new one needs a new approval.
        assertThat(exceptions).containsExactlyInAnyOrder("ui ", "mcp ", "skills install --dir",
                "skills update --dir", "skills remove --dir", "--output", "--yes", "--dry-run", "--quiet",
                "--help", "--version");

        Set<String> all = new TreeSet<>(covered.keySet());
        all.addAll(List.of("ui", "mcp"));
        assertThat(all).isEqualTo(new TreeSet<>(commands.keySet()));
        Set<String> used = new HashSet<>();
        for (Map.Entry<String, Object> e : covered.entrySet()) {
            Map<String, Object> row = map(e.getValue());
            List<Operation> operations = list(row.get("operations")).stream()
                    .map(n -> Operations.find(n).orElseThrow()).toList();
            assertThat(operations).as(e.getKey()).isNotEmpty();
            operations.forEach(o -> used.add(o.name()));
            Map<String, Object> options = map(row.get("options"));
            Set<String> known = new HashSet<>();
            for (List<String> o : names(commands.get(e.getKey()), false)) {
                known.addAll(o);
                assertThat(o.contains("--help") || o.stream().anyMatch(options::containsKey)
                        || o.stream().anyMatch(n -> exceptions.contains(e.getKey() + " " + n)))
                        .as(e.getKey() + " " + o).isTrue();
            }
            for (Object p : list(commands.get(e.getKey()).get("parameters"))) {
                known.add(String.valueOf(map(p).get("label")));
                assertThat(options).as(e.getKey()).containsKey(String.valueOf(map(p).get("label")));
            }
            assertThat(known).as(e.getKey()).containsAll(options.keySet());
            for (Operation o : operations) {
                assertThat(o.view()).isEqualTo(row.get("view"));
            }
            for (Map.Entry<String, Object> option : options.entrySet()) {
                String control = String.valueOf(option.getValue());
                assertThat(control.startsWith("operation ")
                        ? Operations.find(control.substring("operation ".length())).isPresent()
                        : operations.stream().anyMatch(o -> o.arg(control).isPresent()))
                        .as(e.getKey() + " " + option).isTrue();
            }
        }
        assertThat(Operations.ALL.stream().map(Operation::name)).allMatch(used::contains);

        Map<String, Object> global = map(table.get("global"));
        for (List<String> o : names(program, false)) {
            assertThat(o.stream().anyMatch(n -> global.containsKey(n) || exceptions.contains(n))).as("" + o).isTrue();
        }
        for (Map.Entry<String, Object> g : global.entrySet()) {
            String[] place = String.valueOf(g.getValue()).split(": ");
            if (place[0].equals("settings")) {
                assertThat(own().get("views/settings.js")).contains(place[1]);
            } else {
                assertThat(Operations.find(place[0]).orElseThrow().arg(place[1]).map(Arg::option))
                        .contains(g.getKey());
            }
        }
    }

    @Test
    void eachOperationIsInTheModuleOfItsView() throws Exception {
        Map<String, String> files = own();
        for (Operation o : Operations.ALL) {
            assertThat(files.get("views/" + o.view() + ".js")).as(o.name()).contains("'" + o.name() + "'");
            Set<String> names = new HashSet<>();
            for (Arg a : o.args()) {
                assertThat(names.add(a.name())).as(o.name() + " " + a.name()).isTrue();
                assertThat(a.label()).isNotBlank();
            }
        }
        assertThat(Operations.ALL.stream().map(Operation::name)).doesNotHaveDuplicates();
    }

    // ---- content

    @Test
    void theCodeOfThePageHasNoForbiddenConstruct() throws Exception {
        Pattern forbidden = Pattern.compile("innerHTML|outerHTML|insertAdjacentHTML|document\\.write|v-html|javascript:|"
                + "\\beval\\(|new Function|\\btemplate:|srcdoc|\\bon[a-z]+=|unsafe-|importScripts|postMessage");
        for (Map.Entry<String, String> f : own().entrySet()) {
            if (f.getKey().matches(".*\\.(js|html|svg|css)")) {
                assertThat(forbidden.matcher(f.getValue()).results().map(r -> r.group()).toList()).as(f.getKey())
                        .isEmpty();
                // An address outside the server is text in the brand file only.
                assertThat(f.getValue().replace("http://www.w3.org/2000/svg", "").replace("`http://${", ""))
                        .as(f.getKey()).doesNotContain("http://", "https://", "//cdn");
            }
        }
    }

    @Test
    void onlyTheBrandFileHasTheNameAndTheColours() throws Exception {
        Pattern colour = Pattern.compile("#[0-9a-fA-F]{6}\\b|#[0-9a-fA-F]{3}\\b|rgba?\\(\\s*[0-9]|hsla?\\(");
        for (Map.Entry<String, String> f : own().entrySet()) {
            if (!f.getKey().equals("brand.json")) {
                assertThat(f.getValue()).as(f.getKey()).doesNotContain("Monindo");
                assertThat(colour.matcher(f.getValue()).results().map(r -> r.group()).toList()).as(f.getKey())
                        .isEmpty();
            }
        }
        Brand brand = Brand.get();
        assertThat(brand.name("vendor")).isEqualTo("Monindo");
        String report = new Html("Report").paragraph("<b>x</b>").render();
        assertThat(report).contains("Monindo", "modbus", "&lt;b&gt;x", brand.colour(true, "text"), "@media print");
    }

    /** WCAG 2.2 AA: 4.5 for text. */
    @Test
    void theColoursHaveContrastInBothThemes() {
        for (boolean dark : new boolean[] {false, true}) {
            for (String on : List.of("background", "surface", "raised")) {
                for (String text : List.of("text", "muted", "accent", "ok", "warning", "error")) {
                    assertThat(contrast(Brand.get().colour(dark, text), Brand.get().colour(dark, on)))
                            .as(dark + " " + text + " on " + on).isGreaterThanOrEqualTo(4.5);
                }
            }
            assertThat(contrast(Brand.get().colour(dark, "on-accent"), Brand.get().colour(dark, "accent")))
                    .isGreaterThanOrEqualTo(4.5);
        }
    }

    private static double contrast(String a, String b) {
        double x = light(a);
        double y = light(b);
        return (Math.max(x, y) + 0.05) / (Math.min(x, y) + 0.05);
    }

    private static double light(String colour) {
        double[] weight = {0.2126, 0.7152, 0.0722};
        double sum = 0;
        for (int i = 0; i < 3; i++) {
            double c = Integer.parseInt(colour.substring(1 + 2 * i, 3 + 2 * i), 16) / 255.0;
            sum += weight[i] * (c <= 0.04045 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4));
        }
        return sum;
    }

    // ---- command lines

    private static final CommandLines.Files NONE = new CommandLines.Files() {
        @Override
        public CommandLines.Named file(String id, String argument) {
            return new CommandLines.Named("in-" + id, "my file.csv");
        }

        @Override
        public CommandLines.Named tls(String name) {
            return new CommandLines.Named("/tls/" + name, name);
        }

        @Override
        public CommandLines.Named newSet(String name) {
            return new CommandLines.Named("/set/" + name, name);
        }

        @Override
        public CommandLines.Named serve(long number) {
            return new CommandLines.Named("/serve/" + number, "serve.yaml");
        }
    };

    private static CommandLines line(String operation, Map<String, Object> args) {
        return CommandLines.of(Operations.find(operation).orElseThrow(), args, NONE);
    }

    @Test
    void aValueIsNeverAnOption() {
        assertThat(line("write", Map.of("point", "--yes", "values", List.of("-5"), "unit", 3)).real())
                .containsExactly("write", "--unit=3", "--", "--yes", "-5");
        assertThat(line("watch", Map.of("points", List.of("a"), "poll", "--yes")).real())
                .containsExactly("watch", "--poll=--yes", "--", "a");
        assertThat(CommandLines.shell(line("map check", Map.of("file", "7")).shown()))
                .isEqualTo("modbus map check 'my file.csv'");
        assertThat(CommandLines.shell(List.of("it's", "$(x)"))).isEqualTo("modbus 'it'\\''s' '$(x)'");
        assertThat(line("sim", Map.of("map", true, "tls", "a/server", "line", true)).real())
                .containsExactly("sim", "--map", "--tls-files=/tls/a/server");
        assertThat(line("tls cert", Map.of("set", "x")).real()).containsExactly("tls", "cert", "--", "/set/x");
    }

    @Test
    void argumentsOutsideTheirTypeAreRefused() {
        List<Map<String, Object>> wrong = List.of(Map.of("file", "x"), Map.of("points", "a"),
                Map.of("points", List.of("a\0b")), Map.of("points", List.of("x".repeat(1025))),
                Map.of("points", java.util.Collections.nCopies(1001, "a")), Map.of("unit", 256), Map.of("unit", -1),
                Map.of("unit", 1.5), Map.of("unit", "1"), Map.of("type", "int9"), Map.of("points", List.of(1)));
        for (Map<String, Object> args : wrong) {
            assertThat(org.assertj.core.api.Assertions.catchThrowable(() -> line("read", args))).as("" + args)
                    .isInstanceOf(IllegalArgumentException.class);
        }
        for (String operation : List.of("write", "restore", "raw", "site add")) {
            assertThat(org.assertj.core.api.Assertions.catchThrowable(() -> line(operation, Map.of()))).as(operation)
                    .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("is needed");
        }
        assertThat(org.assertj.core.api.Assertions.catchThrowable(() -> line("diff", Map.of("snapshot", "1", "live",
                "yes")))).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void theNamesOfUploadsAreCleaned() {
        assertThat(Store.clean("../../etc/pass\u202ewd")).isEqualTo("pass_wd");
        assertThat(Store.clean("C:\\x\\a b.csv")).isEqualTo("a b.csv");
        assertThat(Store.clean("..")).isEqualTo("file");
        assertThat(Store.clean("a".repeat(300)).getBytes(StandardCharsets.UTF_8)).hasSize(100);
    }
}
