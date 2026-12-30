package com.monindo.protocol.modbus.cli;

import static org.assertj.core.api.Assertions.assertThat;

import com.monindo.protocol.modbus.support.PipeChannel;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.net.ServerSocket;
import java.nio.file.Path;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** {@code sim} as a process of this test, read and written by the client commands, on TCP and on a serial line. */
class ServerTest {

    @TempDir
    Path dir;

    private record Sim(Thread thread, StringWriter out, StringWriter err) implements AutoCloseable {
        static Sim start(Host host, String... args) throws InterruptedException {
            StringWriter out = new StringWriter();
            StringWriter err = new StringWriter();
            Thread t = Thread.ofPlatform().start(() -> Main.run(args, new PrintWriter(out, true),
                    new PrintWriter(err, true), false, host));
            long end = System.nanoTime() + Duration.ofSeconds(10).toNanos();
            while (!out.toString().contains("simulating") && t.isAlive() && System.nanoTime() < end) {
                Thread.sleep(10);
            }
            assertThat(out.toString()).as(err.toString()).contains("simulating");
            return new Sim(t, out, err);
        }

        @Override
        public void close() throws InterruptedException {
            thread.interrupt();
            thread.join(Duration.ofSeconds(10));
        }
    }

    private static int freePort() throws IOException {
        try (ServerSocket s = new ServerSocket(0)) {
            return s.getLocalPort();
        }
    }

    @Test
    void theBuiltInSimulationAnswers() throws Exception {
        try (TestSite site = TestSite.start(dir)) {
            int port = freePort();
            try (Sim sim = Sim.start(site.host(), "sim", "--listen", "127.0.0.1:" + port, "--allow-write",
                    "127.0.0.1", "--duration", "60s")) {
                String target = "127.0.0.1:" + port;
                CliRun read = site.run("--tcp", target, "-u", "1", "read", "hr:0", "ir:0", "ir:20", "--type",
                        "uint16");
                assertThat(read.code()).as(read.err()).isZero();
                assertThat(site.run("--tcp", target, "-u", "1", "write", "hr:0", "550", "--yes").code()).isZero();
                assertThat(site.run("--tcp", target, "-u", "1", "read", "hr:0").out()).contains("550");
                assertThat(site.run("--tcp", target, "-u", "1", "identify").out()).contains("modbus-sim");
            }
        }
    }

    @Test
    void writesAreRefusedByDefault() throws Exception {
        try (TestSite site = TestSite.start(dir)) {
            int port = freePort();
            site.file("sim.yaml", """
                    unit: 3
                    points:
                      - {name: n, address: "hr:0", value: 5, writable: true}
                      - {name: w, address: "ir:0", wave: {min: 1, max: 3, period: 1s}}
                      - {name: c, address: "ir:1", count: {step: 1, every: 100ms}}
                      - {name: t, address: "di:0", toggle: 100ms}
                    """);
            try (Sim sim = Sim.start(site.host(), "sim", "--file", "sim.yaml", "--listen", "127.0.0.1:" + port)) {
                String target = "127.0.0.1:" + port;
                assertThat(site.run("--tcp", target, "-u", "3", "write", "hr:0", "1", "--yes").code()).isEqualTo(4);
                assertThat(site.run("--tcp", target, "-u", "3", "read", "hr:0", "ir:0", "ir:1", "di:0").code())
                        .isZero();
            }
        }
    }

    @Test
    void aSerialLine() throws Exception {
        PipeChannel[] line = PipeChannel.pair();
        try (TestSite site = TestSite.start(dir)) {
            try (Sim sim = Sim.start(site.host(port -> line[0]), "--serial", "A", "sim", "--allow-write", "line")) {
                // A closed pipe cannot open again: one command, which reads the items before and then writes.
                Host master = site.host(port -> line[1]);
                CliRun write = CliRun.of(master, "--serial", "B", "write", "hr:0", "7", "--yes");
                assertThat(write.code()).as(write.err() + sim.err()).isZero();
                assertThat(write.out()).contains("\"before\": [", "600");
            }
        }
    }

    @Test
    void settingsThatAreRefused() throws Exception {
        try (TestSite site = TestSite.start(dir)) {
            assertThat(site.run("sim", "--listen", "0.0.0.0:1599").err()).contains("--allow-from");
            assertThat(site.run("sim", "--listen", "127.0.0.1:0", "--allow-write", "x").code()).isEqualTo(2);
            assertThat(site.run("sim", "--listen", "127.0.0.1:0", "--allow-write", "10.0.0.0/99").code())
                    .isEqualTo(2);
            assertThat(site.run("--tcp", "a", "sim").code()).isEqualTo(2);
            assertThat(site.run("--serial", "A", "sim", "--listen", "127.0.0.1:0").code()).isEqualTo(2);
            assertThat(site.run("sim", "--map").code()).isEqualTo(2);
            assertThat(site.run("sim", "--duration", "x").code()).isEqualTo(2);
            assertThat(site.run("sim", "--file", "none.yaml").code()).isEqualTo(2);
            for (String bad : new String[] {"points: []",
                "points: [{name: a, address: \"ir:0\", writable: true}]",
                "points: [{name: a, address: \"ir:0\", toggle: 1s}]",
                "points: [{name: a, address: \"ir:0\", value: 1, count: {step: 1, every: 1s}}]",
                "points: [{name: a, address: \"ir:0\", wave: {min: 1, max: 2}}]",
                "points: [{name: a, address: \"ir:0\", wave: {min: 1, max: 1e999999999, period: 1s}}]",
                "points: [{name: a, address: \"ir:0\", count: {step: 1e-999999999, every: 1s}}]",
                "points: [{name: a, address: \"zz\"}]",
                "points: [{name: a, address: \"ir:0\", colour: red}]"}) {
                site.file("bad.yaml", bad);
                assertThat(site.run("sim", "--file", "bad.yaml", "--duration", "100ms").code()).as(bad).isEqualTo(2);
            }
        }
    }
}
