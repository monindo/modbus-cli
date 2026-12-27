package com.monindo.protocol.modbus.cli;

import static org.assertj.core.api.Assertions.assertThat;

import com.monindo.protocol.modbus.cli.ScriptedDevice.Act;
import java.nio.file.Path;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** {@code undo} after a {@code probe-write} that lost the device: the second way back. */
class UndoAfterProbeWriteTest {

    @TempDir
    Path dir;

    private CliRun write(TestSite site, ScriptedDevice device, int code, String... args) {
        String[] all = Stream.of(Stream.of("--tcp", device.address(), "-u", "1", "--timeout", "150ms", "probe-write",
                "--file", "w.json", "--yes"), Stream.of(args)).flatMap(s -> s).toArray(String[]::new);
        CliRun r = site.run(all);
        assertThat(r.code()).as(String.join(" ", args) + "\n" + r.out() + r.err()).isEqualTo(code);
        return r;
    }

    @Test
    void undoWorksAfterAPutBackThatGotNoAnswer() throws Exception {
        try (TestSite site = TestSite.start(dir); ScriptedDevice device = new ScriptedDevice()) {
            device.registers[0] = 5;
            boolean[] lost = new boolean[1];
            device.script = (f, a, v) -> {
                if (f == 6 && v == 5) {
                    lost[0] = true;
                }
                return lost[0] ? Act.SILENT : Act.NORMAL;
            };
            CliRun run = write(site, device, 6, "--range", "hr:0");
            assertThat(run.err()).contains("NOT PUT BACK: hr:0, value before [5]", "cannot be read");
            assertThat(device.registers[0]).isEqualTo(6);
            device.script = (f, a, v) -> Act.NORMAL;
            CliRun undo = site.run("--tcp", device.address(), "-u", "1", "undo", "--yes");
            assertThat(undo.code()).as(undo.err()).isZero();
            assertThat(device.registers[0]).isEqualTo(5);
        }
    }

    @Test
    void undoWorksAfterAWriteThatClosedTheConnection() throws Exception {
        try (TestSite site = TestSite.start(dir); ScriptedDevice device = new ScriptedDevice()) {
            device.registers[0] = 5;
            boolean[] lost = new boolean[1];
            device.script = (f, a, v) -> {
                if (f == 6 && !lost[0]) {
                    lost[0] = true;
                    return Act.DONE_AND_CLOSE;
                }
                return lost[0] ? Act.CLOSE : Act.NORMAL;
            };
            write(site, device, 6, "--range", "hr:0");
            assertThat(device.registers[0]).isEqualTo(6);
            device.script = (f, a, v) -> Act.NORMAL;
            CliRun undo = site.run("--tcp", device.address(), "-u", "1", "undo", "--yes");
            assertThat(undo.code()).as(undo.err()).isZero();
            assertThat(device.registers[0]).isEqualTo(5);
        }
    }

    @Test
    void undoFindsAWriteThatArrivedAfterTheRun() throws Exception {
        try (TestSite site = TestSite.start(dir); ScriptedDevice device = new ScriptedDevice()) {
            device.registers[0] = 5;
            boolean[] first = {true};
            device.script = (f, a, v) -> {
                boolean silent = f == 6 && first[0];
                first[0] &= f != 6;
                return silent ? Act.SILENT : Act.NORMAL;
            };
            write(site, device, 6, "--range", "hr:0");
            assertThat(device.registers[0]).isEqualTo(5);
            // The write of function 6 arrives now, long after its time limit.
            device.registers[0] = 6;
            CliRun undo = site.run("--tcp", device.address(), "-u", "1", "undo", "--yes");
            assertThat(undo.code()).as(undo.err()).isZero();
            assertThat(device.registers[0]).isEqualTo(5);
            // A value that no write of the session explains stays.
            device.registers[0] = 77;
            CliRun other = site.run("--tcp", device.address(), "-u", "1", "undo", "--yes");
            assertThat(other.code()).isEqualTo(6);
            assertThat(device.registers[0]).isEqualTo(77);
        }
    }

    /** A run where the first write of function 6 does {@code first}, on a range of two registers. */
    private void range(TestSite site, ScriptedDevice device, Act first) throws Exception {
        device.registers[0] = 5;
        device.registers[1] = 8;
        boolean[] sent = new boolean[1];
        device.script = (f, a, v) -> {
            boolean now = f == 6 && !sent[0];
            sent[0] |= now;
            return now ? first : Act.NORMAL;
        };
        write(site, device, 6, "--range", "hr:0-1");
        assertThat(device.registers).startsWith(5, 8);
    }

    @Test
    void undoFindsALateWriteToAPartOfARange() throws Exception {
        try (TestSite site = TestSite.start(dir); ScriptedDevice device = new ScriptedDevice()) {
            range(site, device, Act.SILENT);
            // Only the first item: the later writes of the run were for both.
            device.registers[0] = 6;
            CliRun undo = site.run("--tcp", device.address(), "-u", "1", "undo", "--yes");
            assertThat(undo.code()).as(undo.err()).isZero();
            assertThat(device.registers).startsWith(5, 8);
        }
    }

    @Test
    void undoFindsALateWriteOfARangeAfterWritesToItsParts() throws Exception {
        try (TestSite site = TestSite.start(dir); ScriptedDevice device = new ScriptedDevice()) {
            device.registers[0] = 5;
            device.registers[1] = 8;
            boolean[] sent = new boolean[1];
            // Function 16 for both is lost, and no later write is for both.
            device.script = (f, a, v) -> {
                boolean now = f == 16 && v == 2 && !sent[0];
                sent[0] |= now;
                return now ? Act.SILENT : f == 23 ? Act.REFUSE : Act.NORMAL;
            };
            write(site, device, 6, "--range", "hr:0-1");
            device.registers[0] = 6;
            device.registers[1] = 9;
            CliRun undo = site.run("--tcp", device.address(), "-u", "1", "undo", "--yes");
            assertThat(undo.code()).as(undo.err()).isZero();
            assertThat(device.registers).startsWith(5, 8);
        }
    }

    @Test
    void undoLeavesAValueThatALateWriteCannotExplain() throws Exception {
        try (TestSite site = TestSite.start(dir); ScriptedDevice device = new ScriptedDevice()) {
            // The run saw the write without an answer in the device, and put it back: it cannot arrive again.
            range(site, device, Act.SILENT_BUT_DONE);
            device.registers[0] = 6;
            CliRun undo = site.run("--tcp", device.address(), "-u", "1", "undo", "--yes");
            assertThat(undo.code()).as(undo.err()).isEqualTo(6);
            assertThat(undo.err()).contains("changed since");
            assertThat(device.registers).startsWith(6, 8);
        }
    }

    @Test
    void undoLeavesASecondReturnOfTheSameValue() throws Exception {
        try (TestSite site = TestSite.start(dir); ScriptedDevice device = new ScriptedDevice()) {
            device.registers[0] = 5;
            device.script = (f, a, v) -> f == 6 && v == 6 ? Act.SILENT_BUT_DONE : Act.NORMAL;
            write(site, device, 6, "--range", "hr:0");
            device.registers[0] = 6;
            CliRun undo = site.run("--tcp", device.address(), "-u", "1", "undo", "--yes");
            assertThat(undo.code()).as(undo.err()).isEqualTo(6);
            assertThat(device.registers[0]).isEqualTo(6);
        }
    }
}
