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

/** {@code probe-write} against devices that are late, closed, limited or that change the value: no silent leftover. */
class ProbeWriteFaultTest {

    @TempDir
    Path dir;

    private CliRun write(TestSite site, ScriptedDevice device, int code, String... args) {
        String[] all = Stream.of(Stream.of("--tcp", device.address(), "-u", "1", "--timeout", "150ms", "probe-write",
                "--file", "w.json", "--yes"), Stream.of(args)).flatMap(s -> s).toArray(String[]::new);
        CliRun r = site.run(all);
        assertThat(r.code()).as(String.join(" ", args) + "\n" + r.out() + r.err()).isEqualTo(code);
        return r;
    }

    private Map<String, Object> report() throws Exception {
        return JsonReader.readObject(Files.readString(dir.resolve("w.json")));
    }

    private void restored() throws Exception {
        assertThat(report()).containsEntry("notRestored", List.of());
    }

    @Test
    void aWriteThatTheDeviceDoesLateIsPutBackToo() throws Exception {
        for (int function : new int[] {6, 23}) {
            Files.deleteIfExists(dir.resolve("w.json"));
            try (TestSite site = TestSite.start(dir); ScriptedDevice device = new ScriptedDevice()) {
                device.registers[0] = 5;
                device.script = (f, a, v) -> f == function ? Act.LATE : Act.NORMAL;
                write(site, device, 6, "--range", "hr:0");
                Thread.sleep(2 * ScriptedDevice.LATE_MILLIS);
                assertThat(device.registers[0]).as("function " + function).isEqualTo(5);
                restored();
                assertThat(report().get("checks").toString()).contains("late-write", "after the time limit");
            }
        }
    }

    @Test
    void aShortOutageDoesNotStopTheWayBack() throws Exception {
        try (TestSite site = TestSite.start(dir); ScriptedDevice device = new ScriptedDevice()) {
            device.registers[0] = 5;
            long[] until = new long[1];
            device.script = (f, a, v) -> {
                if (f == 6 && until[0] == 0) {
                    until[0] = System.nanoTime() + 1_000_000_000L;
                    return Act.NORMAL;
                }
                return until[0] != 0 && System.nanoTime() < until[0] ? Act.CLOSE : Act.NORMAL;
            };
            write(site, device, 6, "--range", "hr:0");
            assertThat(device.registers[0]).isEqualTo(5);
            restored();
        }
    }

    @Test
    void aRangeGoesBackItemByItemWhenTheDeviceHasOnlyFunction6() throws Exception {
        try (TestSite site = TestSite.start(dir); ScriptedDevice device = new ScriptedDevice()) {
            device.registers[0] = 5;
            device.registers[1] = 8;
            // Function 16 writes and is then refused for ever: only function 06 can put both items back.
            int[] sixteen = new int[1];
            device.script = (f, a, v) -> f == 16 && v == 2 && sixteen[0]++ == 0 ? Act.SILENT_BUT_DONE
                    : f == 16 || f == 22 || f == 23 ? Act.REFUSE : Act.NORMAL;
            write(site, device, 6, "--range", "hr:0-1");
            assertThat(device.registers).startsWith(5, 8);
            restored();
            device.coils[0] = 1;
            int[] fifteen = new int[1];
            device.script = (f, a, v) -> f == 15 && v == 2 && fifteen[0]++ == 0 ? Act.SILENT_BUT_DONE
                    : f == 15 ? Act.REFUSE : Act.NORMAL;
            Files.delete(dir.resolve("w.json"));
            write(site, device, 6, "--range", "coil:0-1");
            assertThat(device.coils).startsWith(1, 0);
            restored();
            assertThat(device.writes).allMatch(w -> w.endsWith("@0") || w.endsWith("@1"));
        }
    }

    private void map(TestSite site, ScriptedDevice device) throws IOException {
        site.file("map.csv", "name,address,type\ncount,hr:2,uint32\nlevel,hr:5,uint16\n");
        assertThat(site.run("--tcp", device.address(), "-u", "1", "--timeout", "150ms", "site", "add", "bench").code())
                .isZero();
        assertThat(site.run("--site", "bench", "map", "import", "map.csv").code()).isZero();
    }

    @Test
    void aMixtureOfTwoValuesOfAPointIsTheValueOfAnotherProgram() throws Exception {
        try (TestSite site = TestSite.start(dir); ScriptedDevice device = new ScriptedDevice()) {
            map(site, device);
            // 65535 becomes 65536: [0, 65535], then [1, 0]. Another program writes 0: [0, 0].
            device.registers[3] = 0xFFFF;
            device.script = (f, a, v) -> {
                if (f == 16) {
                    device.registers[2] = 0;
                    device.registers[3] = 0;
                    return Act.CONFIRM_ONLY;
                }
                return Act.NORMAL;
            };
            CliRun run = site.run("--site", "bench", "probe-write", "--point", "count", "--file", "w.json", "--yes");
            assertThat(run.code()).as(run.err()).isEqualTo(6);
            assertThat(device.registers[3]).isZero();
            assertThat(run.err()).contains("NOT PUT BACK: hr:2-3, value before [0, 65535]");
        }
    }

    @Test
    void aValueThatTheDeviceRoundsIsLeftAndExplained() throws Exception {
        try (TestSite site = TestSite.start(dir); ScriptedDevice device = new ScriptedDevice()) {
            device.registers[0] = 100;
            device.script = (f, a, v) -> {
                if (f == 6) {
                    device.registers[0] = (v + 9) / 10 * 10;
                    return Act.CONFIRM_ONLY;
                }
                return Act.NORMAL;
            };
            CliRun run = write(site, device, 6, "--range", "hr:0");
            assertThat(run.err()).contains("NOT PUT BACK: hr:0, value before [100]", "it holds [110]", "rounds",
                    "write [100] yourself");
            assertThat(device.registers[0]).isEqualTo(110);
        }
    }

    @Test
    void aRangeOverAPointOfSeveralRegistersIsRefused() throws Exception {
        try (TestSite site = TestSite.start(dir); ScriptedDevice device = new ScriptedDevice()) {
            map(site, device);
            for (String range : List.of("hr:3-4", "hr:0-2", "hr:2-3")) {
                CliRun run = site.run("--site", "bench", "probe-write", "--range", range, "--yes");
                assertThat(run.code()).as(run.err()).isEqualTo(2);
                assertThat(run.err()).contains("--point 'count'");
            }
            assertThat(device.writes).isEmpty();
            assertThat(site.run("--site", "bench", "probe-write", "--range", "hr:4-5", "--file", "w.json", "--yes")
                    .code()).isZero();
            assertThat(device.writes).allMatch(w -> w.endsWith("@4"));
        }
    }

    @Test
    void anAuditFailureDoesNotHideTheAnswerAndAFileIsNeverReplaced() throws Exception {
        try (TestSite site = TestSite.start(dir); ScriptedDevice device = new ScriptedDevice()) {
            Path audit = dir.resolve("state").resolve("audit.jsonl");
            device.script = (f, a, v) -> {
                if (f == 6 && Files.isRegularFile(audit)) {
                    try {
                        Files.delete(audit);
                        Files.createDirectory(audit);
                    } catch (IOException e) {
                        throw new java.io.UncheckedIOException(e);
                    }
                }
                return f == 6 ? Act.REFUSE : Act.NORMAL;
            };
            write(site, device, 1, "--range", "hr:0-1");
            assertThat(report().get("checks").toString()).contains("target=hr:0,", "exception 1")
                    .doesNotContain("it confirmed");
            String kept = Files.readString(dir.resolve("w.json"));
            int sent = device.functions.size();
            assertThat(write(site, device, 2, "--range", "hr:0").err()).contains("exists");
            assertThat(site.run("--tcp", device.address(), "-u", "1", "probe", "--file", "w.json").code()).isEqualTo(2);
            assertThat(Files.readString(dir.resolve("w.json"))).isEqualTo(kept);
            assertThat(device.functions).hasSize(sent);
        }
    }

    @Test
    void theReportIsOnlyForItsOwner() throws Exception {
        try (TestSite site = TestSite.start(dir); ScriptedDevice device = new ScriptedDevice()) {
            write(site, device, 0, "--range", "hr:7-8");
            assertThat(device.writes).isNotEmpty().allMatch(w -> w.endsWith("@7"));
            if (Files.getFileStore(dir).supportsFileAttributeView("posix")) {
                assertThat(java.nio.file.attribute.PosixFilePermissions.toString(
                        Files.getPosixFilePermissions(dir.resolve("w.json")))).isEqualTo("rw-------");
            }
        }
    }

    @Test
    void theLastLookTriesTheOtherFunctionsToo() throws Exception {
        try (TestSite site = TestSite.start(dir); ScriptedDevice device = new ScriptedDevice()) {
            device.registers[0] = 5;
            long[] until = new long[1];
            // The device never answers function 6. After the write of function 16, it is away for longer than one way back.
            device.script = (f, a, v) -> {
                if (f == 16 && until[0] == 0) {
                    until[0] = System.nanoTime() + 5_000_000_000L;
                    return Act.NORMAL;
                }
                return until[0] != 0 && System.nanoTime() < until[0] ? Act.CLOSE : f == 6 ? Act.SILENT : Act.NORMAL;
            };
            write(site, device, 6, "--range", "hr:0");
            assertThat(device.registers[0]).isEqualTo(5);
            restored();
        }
    }

    /** The first write of function 6 gets no answer; then something changes the value after the last check. */
    private CliRun changedAfterTheChecks(TestSite site, ScriptedDevice device, int value, Act next) throws Exception {
        int[] count = new int[3];
        device.registers[0] = 5;
        device.script = (f, a, v) -> {
            if (f == 6 && count[0]++ == 0) {
                return Act.SILENT;
            }
            if (f == 23) {
                count[1]++;
            } else if (f == 3 && count[1] == 2 && ++count[2] == 2) {
                device.registers[0] = value;
            } else if (f == 6 && count[2] == 2 && device.registers[0] == value) {
                return next;
            }
            return Act.NORMAL;
        };
        return write(site, device, 6, "--range", "hr:0");
    }

    @Test
    void onlyAValueOfTheRunIsALateWrite() throws Exception {
        try (TestSite site = TestSite.start(dir); ScriptedDevice device = new ScriptedDevice()) {
            assertThat(changedAfterTheChecks(site, device, 77, Act.NORMAL).err()).contains("NOT PUT BACK", "it holds [77]");
            assertThat(device.registers[0]).isEqualTo(77);
            assertThat(report().get("checks").toString()).contains("late-write")
                    .doesNotContain("a write arrived after the time limit");
            Files.delete(dir.resolve("w.json"));
            // A late write, and its way back gets no answer.
            changedAfterTheChecks(site, device, 6, Act.SILENT_BUT_DONE);
            assertThat(device.registers[0]).isEqualTo(5);
            restored();
            assertThat(report().get("checks").toString()).contains("a write arrived after the time limit");
        }
    }

    @Test
    void oneUnreadableTargetDoesNotHideAnother() throws Exception {
        try (TestSite site = TestSite.start(dir); ScriptedDevice device = new ScriptedDevice()) {
            int[] last = new int[1];
            device.script = (f, a, v) -> {
                // Function 23 at hr:1 puts back last: then hr:1 is read once, and the last look starts.
                if (f == 23 && a == 1) {
                    last[0]++;
                } else if (f == 3 && last[0] == 2 && a == 0) {
                    device.registers[1] = 77;
                    return Act.REFUSE_VALUE;
                }
                return Act.NORMAL;
            };
            CliRun run = write(site, device, 6, "--range", "hr:0", "--range", "hr:1");
            assertThat(run.err()).contains("NOT PUT BACK: hr:1, value before [0]");
        }
    }

    @Test
    void aLostAnswerToALookIsNoChangedValue() throws Exception {
        try (TestSite site = TestSite.start(dir); ScriptedDevice device = new ScriptedDevice()) {
            device.registers[0] = 5;
            int[] count = new int[2];
            device.script = (f, a, v) -> {
                if (f == 6) {
                    count[0]++;
                }
                return f == 3 && count[0] == 2 && ++count[1] == 2 ? Act.SILENT : Act.NORMAL;
            };
            CliRun run = write(site, device, 0, "--range", "hr:0");
            assertThat(run.err()).doesNotContain("NOT PUT BACK");
            restored();
            assertThat(report().get("notRun").toString()).contains("cannot be read");
        }
    }

    @Test
    void theTextsOfALongRangeAreCut() throws Exception {
        try (TestSite site = TestSite.start(dir); ScriptedDevice device = new ScriptedDevice()) {
            java.util.Arrays.fill(device.registers, 12345);
            device.script = (f, a, v) -> f == 16 && v > 1 ? Act.CONFIRM_ONLY : Act.NORMAL;
            write(site, device, 6, "--range", "hr:0-99");
            for (Object c : (List<?>) report().get("checks")) {
                Map<?, ?> check = (Map<?, ?>) c;
                for (String key : List.of("expected", "actual", "reason")) {
                    if (check.containsKey(key)) {
                        assertThat(check.get(key).toString()).hasSizeLessThanOrEqualTo(300);
                    }
                }
            }
            restored();
        }
    }
}
