package com.monindo.protocol.modbus.cli;

import static org.assertj.core.api.Assertions.assertThat;

import com.monindo.protocol.modbus.cli.ScriptedDevice.Act;
import com.monindo.protocol.modbus.cli.json.JsonReader;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** {@code probe} and {@code probe-write}: what they send, what they put back and what they report. */
class ProbeTest {

    private static final List<Integer> WRITES = List.of(5, 6, 15, 16, 21, 22, 23);

    @TempDir
    Path dir;

    private CliRun run(TestSite site, ScriptedDevice device, int code, String... args) {
        String[] all = Stream.concat(Stream.of("--tcp", device.address(), "-u", "1", "--timeout", "150ms"),
                Stream.of(args)).toArray(String[]::new);
        CliRun r = site.run(all);
        assertThat(r.code()).as(String.join(" ", args) + "\n" + r.out() + r.err()).isEqualTo(code);
        return r;
    }

    private Map<String, Object> report(String name) throws Exception {
        return JsonReader.readObject(Files.readString(dir.resolve(name)));
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> check(Map<String, Object> report, String name) {
        return ((List<Map<String, Object>>) report.get("checks")).stream().filter(c -> name.equals(c.get("check")))
                .findFirst().orElseThrow(() -> new AssertionError(name + " in " + report));
    }

    private static void outcome(Map<String, Object> report, String name, String outcome) {
        assertThat(check(report, name)).as(name).containsEntry("outcome", outcome);
    }

    private void map(TestSite site, String address) throws IOException {
        site.file("map.csv", "name,address,type\nlevel,hr:0,uint16\nflow,hr:2,float32\nrelay,coil:0,bool\n"
                + "label,hr:10,string\ntemp,ir:0,uint16\nfar,hr:50,uint16\n".replace("label,hr:10,string\n", ""));
        assertThat(site.run("--tcp", address, "-u", "1", "site", "add", "bench").code()).isZero();
        assertThat(site.run("--site", "bench", "map", "import", "map.csv").code()).isZero();
    }

    // ---- probe

    @Test
    void probeWritesAReportWithTheDataAndSaysSo() throws Exception {
        try (TestSite site = TestSite.start(dir)) {
            map(site, site.address());
            CliRun run = site.run("--site", "bench", "--read-only", "probe", "--range", "hr:0-2", "-o", "table");
            // hr:3 and hr:50 do not exist: a point of the map that cannot be read is a failure.
            assertThat(run.code()).as(run.out() + run.err()).isEqualTo(6);
            assertThat(run.out()).contains("read-hr-maximum", "2 of 5 points");
            assertThat(run.err()).contains("It holds the address, the names and the values",
                    "send it to dev@monindo.com, also when every check passes", "The report was not sent.");
            assertThat(site.writes).isEmpty();
            String name;
            try (Stream<Path> files = Files.list(dir)) {
                name = files.map(p -> p.getFileName().toString()).filter(f -> f.startsWith("probe-20260102-"))
                        .findFirst().orElseThrow();
            }
            Map<String, Object> r = report(name);
            assertThat(r).containsEntry("schema", "modbus-probe/2").containsEntry("target", "tcp:" + site.address());
            assertThat(r.toString()).contains("level", "vendorName=ACME", "raw=[20", "items=[");
            outcome(r, "read-hr-one", "pass");
            outcome(r, "read-hr-last-address", "pass");
            outcome(r, "points-grouped", "pass");
            outcome(r, "range", "pass");
            outcome(r, "exception-status", "not-applicable");
            outcome(r, "device-identification-2", "pass");
        }
    }

    @Test
    void probeSendsNoWriteToAnyDevice() throws Exception {
        try (TestSite site = TestSite.start(dir); ScriptedDevice device = new ScriptedDevice()) {
            CliRun run = run(site, device, 0, "probe", "--range", "coil:0-3", "--file-record", "4:0:2", "--fifo", "5",
                    "--file", "p.json", "-o", "json");
            assertThat(run.err()).contains("does not identify itself");
            assertThat(device.functions).doesNotContainAnyElementsOf(WRITES).contains(20, 24);
            outcome(report("p.json"), "file-record", "not-applicable");
            run(site, device, 2, "probe", "--file-record", "4:0");
            run(site, device, 2, "probe", "--fifo", "70000");
            run(site, device, 2, "probe", "--range", "hr:0-3000");
            run(site, device, 1, "probe", "--file", "no/such/directory/p.json");
        }
    }

    @Test
    void probeFindsASmallerMaximumAndSurvivesAClosedConnection() throws Exception {
        try (TestSite site = TestSite.start(dir); ScriptedDevice device = new ScriptedDevice()) {
            device.script = (f, a, n) -> f == 3 && n > 40 && a == 0 ? Act.REFUSE_VALUE : f == 7 ? Act.CLOSE
                    : f == 11 ? Act.SILENT : Act.NORMAL;
            run(site, device, 6, "probe", "--range", "hr:0-59", "--file", "p.json");
            Map<String, Object> r = report("p.json");
            outcome(r, "read-hr-maximum", "variant");
            assertThat(check(r, "read-hr-maximum").get("reason").toString()).contains("31 work");
            outcome(r, "range", "pass");
            assertThat(check(r, "exception-status")).containsEntry("actual", "connection closed")
                    .containsEntry("outcome", "no-answer");
            outcome(r, "diagnostic-echo", "not-applicable");
            outcome(r, "comm-event-counter", "no-answer");
            outcome(r, "comm-event-log", "not-applicable");
        }
    }

    @Test
    void aSilentDeviceAndNoDevice() throws Exception {
        try (TestSite site = TestSite.start(dir); ScriptedDevice device = new ScriptedDevice()) {
            device.script = (f, a, v) -> Act.SILENT;
            run(site, device, 3, "probe", "--file", "p.json");
            outcome(report("p.json"), "read-coil-one", "no-answer");
            device.close();
            run(site, device, 3, "probe", "--file", "none.json");
            assertThat(dir.resolve("none.json")).doesNotExist();
        }
    }

    // ---- probe-write

    @Test
    void probeWriteChecksEachFunctionAndPutsTheValuesBack() throws Exception {
        try (TestSite site = TestSite.start(dir); ScriptedDevice device = new ScriptedDevice()) {
            device.registers[0] = 0xFFFF;
            device.registers[2] = 0x4020;
            device.registers[21] = 7;
            device.coils[0] = 1;
            map(site, device.address());
            String[] line = {"--site", "bench", "probe-write", "--point", "level", "--point", "flow", "--point", "relay",
                "--range", "hr:20-21", "--range", "coil:4-6", "--file", "w.json", "--yes"};
            CliRun run = site.run(line);
            assertThat(run.code()).as(run.out() + run.err()).isZero();
            assertThat(run.err()).contains("test bench", "The report was not sent.", "level (hr:0): [65535] becomes [65534]");
            assertThat(device.registers).startsWith(0xFFFF, 0, 0x4020, 0).contains(7);
            assertThat(device.registers[21]).isEqualTo(7);
            assertThat(device.coils).startsWith(1, 0, 0, 0, 0, 0, 0);
            assertThat(device.functions).contains(5, 6, 15, 16, 22, 23);
            Map<String, Object> r = report("w.json");
            assertThat(r).containsEntry("schema", "modbus-probe-write/1").containsEntry("notRestored", List.of());
            assertThat(check(r, "register-writes")).containsEntry("actual", "both");
            // A value of two registers is never written in parts.
            assertThat(r.get("checks").toString()).doesNotContain("check=write-single-register, function=6, target=hr:2-3");
            // Nothing is left to undo.
            assertThat(site.run("--site", "bench", "undo", "--yes").err()).contains("nothing to write");
        }
    }

    @Test
    void probeWriteWithoutATargetWithADryRunAndWithALockWritesNothing() throws Exception {
        try (TestSite site = TestSite.start(dir); ScriptedDevice device = new ScriptedDevice()) {
            map(site, device.address());
            CliRun list = site.run("--site", "bench", "probe-write", "-o", "table");
            assertThat(list.code()).isZero();
            assertThat(list.out()).contains("level", "relay", "Nothing was sent", "--point 'level' --dry-run")
                    .doesNotContain("temp");
            assertThat(run(site, device, 0, "probe-write", "-o", "json").out()).contains("--range hr:10-11");
            assertThat(run(site, device, 0, "probe-write", "-o", "table").out()).contains("No point map");
            assertThat(run(site, device, 0, "probe-write", "--range", "hr:0", "--dry-run", "-o", "json").out())
                    .contains("\"dryRun\": true", "put back [0]");
            assertThat(run(site, device, 0, "probe-write", "--range", "hr:0", "--dry-run", "-o", "table").out())
                    .contains("would write [1] to hr:0 with function 6");
            run(site, device, 5, "probe-write", "--range", "hr:0", "--read-only", "--yes");
            run(site, device, 5, "probe-write", "--range", "hr:0");
            run(site, device, 5, "probe-write", "--range", "hr:99-100", "--yes");
            run(site, device, 2, "probe-write", "--range", "ir:0", "--yes");
            run(site, device, 2, "probe-write", "--range", "hr:0-121", "--yes");
            run(site, device, 2, "probe-write", "--range", "hr:0-3", "--range", "hr:3", "--yes");
            run(site, device, 2, "probe-write", "--point", "nobody", "--yes");
            assertThat(site.run("--tcp", device.address(), "-u", "0", "probe-write", "--range", "hr:0", "--yes").code())
                    .isEqualTo(2);
            CliRun agent = CliRun.of(site.host().forAgent("mcp", q -> java.util.Optional.of(true)), "--site", "bench",
                    "probe-write", "--point", "level", "--yes");
            assertThat(agent.code()).as(agent.err()).isEqualTo(5);
            assertThat(device.functions).doesNotContainAnyElementsOf(WRITES);
            try (Stream<Path> files = Files.list(dir)) {
                assertThat(files.map(p -> p.getFileName().toString())).noneMatch(f -> f.startsWith("probe-write"));
            }
        }
    }

    @Test
    void aDeviceWithOneOfTheTwoRegisterFunctions() throws Exception {
        try (TestSite site = TestSite.start(dir); ScriptedDevice device = new ScriptedDevice()) {
            device.script = (f, a, v) -> f == 6 || f == 22 || f == 23 ? Act.REFUSE : Act.NORMAL;
            run(site, device, 0, "probe-write", "--range", "hr:0-1", "--file", "w.json", "--yes");
            Map<String, Object> r = report("w.json");
            assertThat(check(r, "register-writes")).containsEntry("outcome", "variant")
                    .containsEntry("actual", "multiple");
            assertThat(check(r, "mask-write-register").get("reason").toString()).contains("maskWrite");
            device.script = (f, a, v) -> f == 16 ? Act.REFUSE : Act.NORMAL;
            run(site, device, 0, "probe-write", "--range", "hr:0", "--file", "w2.json", "--yes");
            assertThat(check(report("w2.json"), "register-writes")).containsEntry("actual", "single");
        }
    }

    @Test
    void aWriteWithoutAnAnswerIsPutBack() throws Exception {
        try (TestSite site = TestSite.start(dir); ScriptedDevice device = new ScriptedDevice()) {
            device.registers[0] = 5;
            int[] first = {1};
            // One lost answer before the plan does not matter.
            device.script = (f, a, v) -> f == 3 && first[0]-- > 0 ? Act.SILENT : f == 6 ? Act.SILENT_BUT_DONE
                    : f == 16 ? Act.WRONG_ECHO : Act.NORMAL;
            run(site, device, 6, "probe-write", "--range", "hr:0", "--file", "w.json", "--yes");
            assertThat(device.registers[0]).isEqualTo(5);
            Map<String, Object> r = report("w.json");
            assertThat(check(r, "write-single-register").get("reason").toString()).contains("holds the new value");
            assertThat(r).containsEntry("notRestored", List.of());
        }
    }

    @Test
    void aConfirmedWriteWithoutEffectAndAValueOfAnotherProgram() throws Exception {
        try (TestSite site = TestSite.start(dir); ScriptedDevice device = new ScriptedDevice()) {
            device.script = (f, a, v) -> f == 6 ? Act.CONFIRM_ONLY : Act.NORMAL;
            run(site, device, 6, "probe-write", "--range", "hr:0", "--file", "w.json", "--yes");
            outcome(report("w.json"), "write-single-register", "fail");

            // Another program writes 77 as soon as function 6 arrives: the run leaves it.
            device.script = (f, a, v) -> {
                if (f == 6) {
                    device.registers[0] = 77;
                    return Act.CONFIRM_ONLY;
                }
                return Act.NORMAL;
            };
            int before = device.functions.size();
            CliRun run = run(site, device, 6, "probe-write", "--range", "hr:0", "--file", "w2.json", "--yes");
            assertThat(run.err()).contains("NOT PUT BACK: hr:0, value before [0]");
            assertThat(device.registers[0]).isEqualTo(77);
            assertThat(device.functions.subList(before, device.functions.size())).contains(6)
                    .doesNotContain(16, 22, 23);
            assertThat(report("w2.json").get("notRestored").toString()).contains("hr:0", "before=[0]");
        }
    }

    @Test
    void aValueThatMovesIsNotWritten() throws Exception {
        try (TestSite site = TestSite.start(dir); ScriptedDevice device = new ScriptedDevice()) {
            device.script = (f, a, v) -> {
                if (f == 3 && a == 0) {
                    device.registers[0]++;
                }
                return Act.NORMAL;
            };
            CliRun run = run(site, device, 5, "probe-write", "--range", "hr:0", "--yes");
            assertThat(run.err()).contains("changes by itself", "Nothing was sent");
        }
    }

    @Test
    void anAuditTrailThatFailsStopsTheChecksButNotTheWayBack() throws Exception {
        try (TestSite site = TestSite.start(dir); ScriptedDevice device = new ScriptedDevice()) {
            Path audit = dir.resolve("state").resolve("audit.jsonl");
            device.registers[0] = 5;
            device.script = (f, a, v) -> {
                if (f == 6 && Files.isRegularFile(audit)) {
                    try {
                        Files.delete(audit);
                        Files.createDirectory(audit);
                    } catch (IOException e) {
                        throw new java.io.UncheckedIOException(e);
                    }
                }
                return Act.NORMAL;
            };
            CliRun run = run(site, device, 1, "probe-write", "--range", "hr:0", "--file", "w.json", "--yes");
            assertThat(run.err()).contains("the audit trail");
            assertThat(device.registers[0]).isEqualTo(5);
            assertThat(device.functions).contains(6).doesNotContain(16, 22, 23);
            assertThat(report("w.json").get("notRun").toString()).contains("the audit trail failed");
        }
    }
}
