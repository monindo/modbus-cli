package com.monindo.protocol.modbus.cli;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The packaged command as a process. It runs when {@code -Dmodbus.cli.command} gives the command, such as
 * {@code java -jar target/modbus-cli-X.Y.Z-all.jar}.
 */
class BinaryTest {

    @TempDir
    Path dir;

    private record Result(int code, String out) {
    }

    private Process start(String... args) throws IOException {
        List<String> command = new ArrayList<>(Arrays.asList(System.getProperty("modbus.cli.command").split(" ")));
        command.addAll(Arrays.asList(args));
        ProcessBuilder b = new ProcessBuilder(command).redirectErrorStream(true);
        b.environment().put("MODBUS_CONFIG_DIR", dir.resolve("config").toString());
        b.environment().put("MODBUS_STATE_DIR", dir.resolve("state").toString());
        return b.start();
    }

    private Result run(String... args) throws IOException, InterruptedException {
        Process p = start(args);
        String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertThat(p.waitFor(30, TimeUnit.SECONDS)).isTrue();
        return new Result(p.exitValue(), out);
    }

    @Test
    void theCommandSimulatesReadsAndWrites() throws IOException, InterruptedException {
        assumeTrue(!System.getProperty("modbus.cli.command", "").isBlank(), "no packaged command given");
        assertThat(run("version").out()).contains("modbus-serial-jserialcomm");
        assertThat(run("skills", "list").out()).contains("modbus-cli");
        int port;
        try (ServerSocket s = new ServerSocket(0)) {
            port = s.getLocalPort();
        }
        String target = "127.0.0.1:" + port;
        Process sim = start("sim", "--listen", target, "--allow-write", "127.0.0.1", "--duration", "60s");
        try {
            assertThat(sim.inputReader().readLine()).contains("simulating");
            Result write = run("--tcp", target, "-u", "1", "write", "hr:0", "550", "--yes");
            assertThat(write.code()).as(write.out()).isZero();
            Result read = run("--tcp", target, "-u", "1", "read", "hr:0");
            assertThat(read.out()).contains("550").doesNotContain("EventLog");
        } finally {
            sim.destroy();
            assertThat(sim.waitFor(10, TimeUnit.SECONDS)).isTrue();
        }
    }

    @Test
    void ctrlCPutsTheValuesOfProbeWriteBack() throws IOException, InterruptedException {
        assumeTrue(!System.getProperty("modbus.cli.command", "").isBlank(), "no packaged command given");
        try (ScriptedDevice device = new ScriptedDevice()) {
            java.util.concurrent.CountDownLatch written = new java.util.concurrent.CountDownLatch(1);
            device.registers[0] = 5;
            device.script = (f, a, v) -> {
                if (f == 6) {
                    written.countDown();
                    // The value is in the device, and the answer does not come: the run waits for it.
                    return ScriptedDevice.Act.SILENT_BUT_DONE;
                }
                return ScriptedDevice.Act.NORMAL;
            };
            Path report = dir.resolve("w.json");
            Process p = start("--tcp", device.address(), "-u", "1", "--timeout", "2s", "probe-write", "--range", "hr:0",
                    "--file", report.toString(), "--yes");
            assertThat(written.await(20, TimeUnit.SECONDS)).isTrue();
            // SIGTERM takes the same way as Ctrl+C: the shutdown hook. Process.destroy() would also close the output.
            assertThat(p.toHandle().destroy()).isTrue();
            String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            assertThat(p.waitFor(30, TimeUnit.SECONDS)).isTrue();
            assertThat(p.exitValue()).as(out).isEqualTo(143);
            assertThat(out).contains("put back first");
            assertThat(device.registers[0]).isEqualTo(5);
            assertThat(device.functions).doesNotContain(23);
            assertThat(java.nio.file.Files.readString(report)).contains("\"notRestored\": []", "stopped");
        }
    }

    @Test
    void aStopNamesTheValuesOfADeviceThatIsGone() throws IOException, InterruptedException {
        assumeTrue(!System.getProperty("modbus.cli.command", "").isBlank(), "no packaged command given");
        try (ScriptedDevice device = new ScriptedDevice()) {
            java.util.concurrent.CountDownLatch gone = new java.util.concurrent.CountDownLatch(1);
            device.registers[15] = 5;
            device.script = (f, a, v) -> {
                if (gone.getCount() == 0) {
                    return ScriptedDevice.Act.SILENT;
                }
                if (f == 6 && a == 15) {
                    gone.countDown();
                    return ScriptedDevice.Act.SILENT_BUT_DONE;
                }
                return ScriptedDevice.Act.NORMAL;
            };
            Path report = dir.resolve("gone.json");
            java.util.List<String> args = new java.util.ArrayList<>(java.util.List.of("--tcp", device.address(), "-u", "1",
                    "probe-write", "--file", report.toString(), "--yes"));
            for (int i = 0; i < 16; i++) {
                args.addAll(java.util.List.of("--range", "hr:" + i));
            }
            Process p = start(args.toArray(String[]::new));
            assertThat(gone.await(30, TimeUnit.SECONDS)).isTrue();
            assertThat(p.toHandle().destroy()).isTrue();
            String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            assertThat(p.waitFor(30, TimeUnit.SECONDS)).isTrue();
            assertThat(p.exitValue()).as(out).isEqualTo(143);
            assertThat(out).contains("NOT PUT BACK: hr:15, value before [5]").doesNotContain("without a report");
            assertThat(java.nio.file.Files.readString(report)).contains("notRestored", "hr:15");
        }
    }
}
