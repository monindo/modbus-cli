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
}
