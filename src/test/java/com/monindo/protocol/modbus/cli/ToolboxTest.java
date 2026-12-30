package com.monindo.protocol.modbus.cli;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Snapshot, diff, restore, undo, audit, survey, probe, checkout, the line functions and MCP, against a server. */
class ToolboxTest {

    @TempDir
    Path dir;

    private static CliRun ok(TestSite site, String... args) {
        CliRun run = site.run(args);
        assertThat(run.code()).as(String.join(" ", args) + "\n" + run.out() + run.err()).isZero();
        return run;
    }

    private static CliRun target(TestSite site, int code, String... args) {
        String[] line = new String[args.length + 4];
        line[0] = "--tcp";
        line[1] = site.address();
        line[2] = "--unit";
        line[3] = "1";
        System.arraycopy(args, 0, line, 4, args.length);
        CliRun run = site.run(line);
        assertThat(run.code()).as(String.join(" ", args) + "\n" + run.out() + run.err()).isEqualTo(code);
        return run;
    }

    @Test
    void snapshotDiffRestoreAndUndo() throws IOException {
        try (TestSite site = TestSite.start(dir)) {
            String before = dir.resolve("before.json").toString();
            String after = dir.resolve("after.json").toString();
            target(site, 0, "snapshot", "--range", "hr:0-2", "--range", "coil:0", "--to", before);
            assertThat(target(site, 0, "snapshot", "--range", "hr:0", "-o", "table").out()).contains("hr:0");
            target(site, 0, "write", "hr:0", "111", "--yes");
            target(site, 0, "write", "hr:1", "222", "--yes");
            target(site, 0, "snapshot", "--range", "hr:0-2", "--to", after);
            assertThat(target(site, 0, "diff", before, after, "-o", "table").out()).contains("hr:0", "111");
            assertThat(target(site, 0, "diff", before, "--live", "-o", "json").out()).contains("\"same\": false");

            assertThat(target(site, 0, "restore", before, "--dry-run").out()).contains("\"dryRun\": true");
            target(site, 0, "restore", before, "--yes");
            assertThat(target(site, 0, "diff", before, "--live", "-o", "json").out()).contains("\"same\": true");

            // The last session is the restore: undo writes 111 and 222 again.
            target(site, 0, "undo", "--yes");
            assertThat(target(site, 0, "read", "hr:0", "-o", "json").out()).contains("\"value\": 111");
            // A value that changed since stays.
            target(site, 0, "write", "hr:2", "1", "--yes");
            String session = site.run("audit", "log", "-o", "json", "--last", "1").out()
                    .replaceAll("(?s).*\"session\": \"([0-9a-f-]+)\".*", "$1");
            target(site, 0, "write", "hr:2", "2", "--yes");
            assertThat(target(site, 6, "undo", "--session", session, "--yes").err()).contains("changed since");
            assertThat(ok(site, "audit", "log", "-o", "table").out()).contains("restore", "undo", "write");
            target(site, 2, "undo", "--session", "nothing", "--yes");
            target(site, 2, "diff", before);
            target(site, 2, "snapshot");
            Files.writeString(dir.resolve("bad.json"), "{\"schema\": \"other\"}");
            target(site, 2, "diff", dir.resolve("bad.json").toString(), "--live");
        }
    }

    @Test
    void surveyHealthProbeAndTheLineFunctions() throws IOException {
        try (TestSite site = TestSite.start(dir)) {
            String report = dir.resolve("survey.html").toString();
            CliRun survey = target(site, 0, "survey", "--units", "1-2", "--addresses", "--to", "20", "--report",
                    report, "-o", "json");
            assertThat(survey.out()).contains("modbus-cli/survey/1", "hr:");
            assertThat(Files.readString(dir.resolve("survey.html"))).contains("<h1>Modbus survey</h1>", "<!DOCTYPE html>");
            assertThat(target(site, 0, "survey", "--units", "1", "-o", "table").out()).contains("VENDOR");
            assertThat(target(site, 0, "audit", "health", "--count", "3", "-o", "table").out()).contains("3/3");
            assertThat(target(site, 0, "audit", "health", "--units", "1", "--count", "2", "-o", "json").out())
                    .contains("\"answered\": 2");
            CliRun probe = target(site, 0, "probe", "-o", "json");
            assertThat(probe.out()).contains(site.address(), "\"schema\": \"modbus-probe/2\"", "\"value\"");
            assertThat(probe.err()).contains("It holds the address, the names and the values of the device.");
            target(site, 2, "probe", "--include-values");

            // A Modbus TCP server has no serial line functions: each command reports the exception.
            target(site, 4, "diag", "echo");
            target(site, 4, "diag", "counters");
            target(site, 4, "diag", "status");
            target(site, 4, "diag", "control", "--action", "restart", "--yes");
            target(site, 2, "diag", "control", "--action", "erase", "--yes");
            target(site, 5, "diag", "control", "--action", "restart");
            target(site, 4, "file", "get", "1", "0", "2");
            target(site, 2, "file", "get", "0", "0", "2");
            target(site, 4, "file", "put", "1", "0", "7", "--yes");
            target(site, 4, "fifo", "0");
            target(site, 4, "raw", "65", "0102", "--yes");
            assertThat(target(site, 0, "raw", "65", "--dry-run", "-o", "table").out()).contains("would send");
            target(site, 2, "raw", "3", "00", "--yes");
            target(site, 5, "raw", "65", "--read-only");
        }
    }

    @Test
    void checkoutWritesTheValuesBack() throws IOException {
        try (TestSite site = TestSite.start(dir)) {
            target(site, 0, "write", "hr:0", "5", "--yes");
            Files.writeString(dir.resolve("plan.yaml"), """
                    defaults: {settle: 200ms}
                    points:
                      - {name: setpoint, command: {point: "hr:0", value: 50}}
                      - {name: coil, command: {point: "coil:0", value: "on"}, expect: {value: "on"}}
                      - {name: follows, command: {point: "hr:1", value: 3}, expect: {point: "hr:2", min: 100}}
                      - {name: "<b>", read: {point: "hr:0"}, expect: {min: 0, max: 100}}
                    """);
            String plan = dir.resolve("plan.yaml").toString();
            target(site, 0, "checkout", plan, "--dry-run");
            target(site, 5, "checkout", plan);
            CliRun run = target(site, 6, "checkout", plan, "--yes", "-o", "json", "--report",
                    dir.resolve("r.html").toString(), "--junit", dir.resolve("r.xml").toString());
            assertThat(run.out()).contains("\"passed\": 3", "\"notRestored\": []");
            assertThat(target(site, 0, "read", "hr:0", "-o", "json").out()).contains("\"value\": 5");
            assertThat(Files.readString(dir.resolve("r.html"))).contains("&lt;b&gt;").doesNotContain("<b>");
            assertThat(Files.readString(dir.resolve("r.xml"))).contains("failures=\"1\"", "values written back");
            assertThat(target(site, 6, "checkout", plan, "--yes", "-o", "table").out()).contains("written back");

            Files.writeString(dir.resolve("other.yaml"),
                    "site: plant\npoints: [{read: {point: \"hr:0\"}, expect: {value: 1}}]");
            target(site, 5, "checkout", dir.resolve("other.yaml").toString(), "--yes");
            Files.writeString(dir.resolve("bad.yaml"), "points: [{read: {point: \"hr:0\"}}]");
            target(site, 2, "checkout", dir.resolve("bad.yaml").toString());
            // The digits of such a number do not fit in the memory: the plan is refused before a write.
            for (String bad : List.of(
                    "points: [{read: {point: \"hr:0\"}, expect: {min: 1e999999999}}]",
                    "points: [{read: {point: \"hr:0\"}, expect: {value: 1e999999999}}]",
                    "points: [{read: {point: \"hr:0\"}, expect: {value: 1, tolerance: 1e-999999999}}]",
                    "defaults: {tolerance: 1e999999999}\npoints: [{read: {point: \"hr:0\"}, expect: {value: 1}}]")) {
                Files.writeString(dir.resolve("bad.yaml"), bad);
                assertThat(target(site, 2, "checkout", dir.resolve("bad.yaml").toString(), "--yes").err()).as(bad)
                        .contains("bad.yaml", "the exponent of the number");
            }
        }
    }

    @Test
    void undoNeverSendsAValueInBetween() throws IOException {
        try (TestSite site = TestSite.start(dir)) {
            target(site, 0, "write", "hr:0", "5", "--yes");
            Files.writeString(dir.resolve("plan.yaml"),
                    "points: [{name: a, command: {point: \"hr:0\", value: 50}}]");
            target(site, 0, "checkout", dir.resolve("plan.yaml").toString(), "--yes");
            // The checkout wrote 50, then 5 again: there is nothing to undo.
            CliRun none = target(site, 0, "undo", "--yes");
            assertThat(none.out() + none.err()).contains("nothing to write").doesNotContain("50");

            // One session that wrote 6 then 7 to hr:0, and hr:0-1 in between.
            target(site, 0, "write", "hr:0", "6", "--yes");
            target(site, 0, "write", "hr:0", "8", "9", "--yes");
            target(site, 0, "write", "hr:0", "7", "--yes");
            Path trail = dir.resolve("state/audit.jsonl");
            List<String> lines = new ArrayList<>(Files.readAllLines(trail));
            for (int i = lines.size() - 3; i < lines.size(); i++) {
                lines.set(i, lines.get(i).replaceAll("\"session\":\"[^\"]+\"", "\"session\":\"one\""));
            }
            Files.write(trail, lines);
            CliRun plan = target(site, 0, "undo", "--dry-run", "-o", "json");
            assertThat(plan.out().split("\"summary\"", -1)).hasSize(2);
            assertThat(plan.out()).contains("undo: write back [5, 1] to hr:0");
            target(site, 0, "undo", "--yes");
            assertThat(target(site, 0, "read", "hr:0", "-o", "json").out()).contains("\"value\": 5,");
            assertThat(Files.readAllLines(trail)).hasSize(lines.size() + 1);
        }
    }

    @Test
    void checkoutWritesTheValuesBackOnCtrlC() throws Exception {
        try (TestSite site = TestSite.start(dir)) {
            target(site, 0, "write", "hr:0", "5", "--yes");
            Files.writeString(dir.resolve("long.yaml"), """
                    points:
                      - {name: slow, command: {point: "hr:0", value: 50}, expect: {value: 99}, settle: 1m}
                      - {name: never, command: {point: "hr:1", value: 3}}
                    """);
            // As the shutdown hook of the JVM: another thread runs the action while the command still runs.
            AtomicReference<Runnable> hook = new AtomicReference<>();
            Host host = site.host().withShutdown((name, action) -> {
                hook.set(action);
                return () -> { };
            });
            CompletableFuture<CliRun> run = CompletableFuture.supplyAsync(() -> CliRun.of(host, "--tcp",
                    site.address(), "--unit", "1", "checkout", dir.resolve("long.yaml").toString(), "--yes"));
            while (!target(site, 0, "read", "hr:0", "-o", "json").out().contains("\"value\": 50")) {
                Thread.sleep(50);
            }
            hook.get().run();
            CliRun end = run.get(30, TimeUnit.SECONDS);
            assertThat(end.code()).as(end.out() + end.err()).isEqualTo(6);
            assertThat(end.out()).contains("not-run", "\"notRestored\": []");
            assertThat(target(site, 0, "read", "hr:0", "-o", "json").out()).contains("\"value\": 5,")
                    .doesNotContain("\"value\": 50");
        }
    }

    @Test
    void theMcpServerGivesReadOnlyTools() throws IOException {
        try (TestSite site = TestSite.start(dir)) {
            String input = """
                    {"jsonrpc":"2.0","id":0,"method":"tools/list"}
                    {"jsonrpc":"2.0","id":1,"method":"initialize","params":{}}
                    {"jsonrpc":"2.0","method":"notifications/initialized"}
                    {"jsonrpc":"2.0","id":2,"method":"tools/list"}
                    {"jsonrpc":"2.0","id":3,"method":"tools/call","params":{"name":"read","arguments":{"points":["hr:0"]}}}
                    {"jsonrpc":"2.0","id":4,"method":"tools/call","params":{"name":"write","arguments":{}}}
                    {"jsonrpc":"2.0","id":5,"method":"tools/call","params":{"name":"read","arguments":{"tcp":"x"}}}
                    {"jsonrpc":"2.0","id":6,"method":"tools/call","params":{"name":"read","arguments":{"points":["--yes"]}}}
                    {"jsonrpc":"2.0","id":7,"method":"tools/call","params":{"name":"watch","arguments":{"points":["hr:0"],"seconds":1}}}
                    {"jsonrpc":"2.0","id":8,"method":"server/discover","params":{"_meta":{"io.modelcontextprotocol/protocolVersion":"2026-07-28"}}}
                    {"jsonrpc":"2.0","id":9,"method":"ping"}
                    nonsense
                    """;
            CliRun run = CliRun.of(site.host().withStdin(new ByteArrayInputStream(
                    input.getBytes(StandardCharsets.UTF_8))), "--tcp", site.address(), "--unit", "1", "mcp");
            assertThat(run.code()).as(run.err()).isZero();
            String[] lines = run.out().strip().split("\n");
            assertThat(lines).hasSize(11);
            assertThat(lines[0]).contains("\"error\"");
            assertThat(lines[2]).contains("\"scan_units\"", "\"probe\"").doesNotContain("\"write\"");
            assertThat(lines[3]).contains("\"isError\":false", "modbus-cli/read/1");
            assertThat(lines[4]).contains("unknown tool");
            assertThat(lines[5]).contains("unknown argument");
            assertThat(lines[6]).contains("\"isError\":true");
            assertThat(lines[7]).contains("modbus-cli/watch/1");
            assertThat(lines[8]).contains("supportedVersions", "\"resultType\":\"complete\"");
            assertThat(lines[10]).contains("parse error");
        }
    }
}
