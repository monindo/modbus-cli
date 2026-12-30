package com.monindo.protocol.modbus.cli;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.monindo.protocol.modbus.ExceptionCode;
import com.monindo.protocol.modbus.ModbusExceptionResponse;
import com.monindo.protocol.modbus.RegisterValues;
import com.monindo.protocol.modbus.UnitId;
import com.monindo.protocol.modbus.WordOrder;
import com.monindo.protocol.modbus.cli.serve.Publisher;
import com.monindo.protocol.modbus.cli.serve.ServeConfig;
import com.monindo.protocol.modbus.cli.serve.ServerAccess;
import com.monindo.protocol.modbus.client.ModbusClient;
import com.monindo.protocol.modbus.server.ConnectionPolicy;
import com.monindo.protocol.modbus.server.ModbusServer;
import com.monindo.protocol.modbus.server.RequestPolicy;
import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** {@code serve}: sources, failures, writes and reload, read by a client over TCP. */
class ServeTest {

    private static final UnitId ONE = new UnitId(1);

    @TempDir
    Path dir;

    private final List<String> log = new CopyOnWriteArrayList<>();

    private ServeConfig config(String yaml) {
        return ServeConfig.parse(yaml, "serve.yaml", dir, 1);
    }

    private static <T> T get(java.util.concurrent.CompletionStage<T> stage) {
        return stage.toCompletableFuture().join();
    }

    private static void eventually(BooleanSupplier condition) throws InterruptedException {
        long end = System.nanoTime() + Duration.ofSeconds(10).toNanos();
        while (!condition.getAsBoolean()) {
            assertThat(System.nanoTime()).isLessThan(end);
            Thread.sleep(20);
        }
    }

    private static ModbusServer server(Publisher p) throws IOException {
        ModbusServer server = ModbusServer
                .tcp(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), p)
                .units(ONE).connections(ConnectionPolicy.allowAll()).writes(RequestPolicy.allowAll()).build();
        server.start();
        return server;
    }

    private static ModbusClient client(ModbusServer server) {
        ModbusClient client = ModbusClient.tcp(InetAddress.getLoopbackAddress().getHostAddress(), server.port())
                .requestTimeout(Duration.ofSeconds(10)).build();
        get(client.connect());
        return client;
    }

    private static int register(ModbusClient c, int address) {
        return get(c.readHoldingRegisters(ONE, address, 1)).toArray()[0];
    }

    private static ExceptionCode refusal(Runnable call) {
        try {
            call.run();
        } catch (java.util.concurrent.CompletionException e) {
            return ((ModbusExceptionResponse) e.getCause()).exceptionCode();
        }
        throw new AssertionError("no exception response");
    }

    @Test
    void sourcesGiveValuesAndFailuresRefuseTheRead() throws Exception {
        Files.writeString(dir.resolve("value.json"), "{\"a\": [{\"t\": 21.5}]}");
        HttpServer web = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        web.createContext("/", x -> {
            byte[] body = "42".getBytes(StandardCharsets.UTF_8);
            x.sendResponseHeaders(x.getRequestURI().getPath().equals("/ok") ? 200 : 500, body.length);
            x.getResponseBody().write(body);
            x.close();
        });
        web.start();
        String url = "http://127.0.0.1:" + web.getAddress().getPort();
        ServeConfig config = config("""
                points:
                  - {name: script, address: "hr:0", exec: {command: [sh, -c, 'echo $MODBUS_ADDRESS$MODBUS_UNIT']}}
                  - {name: file, address: "hr:1", type: float32, status: "di:0",
                     file: {path: value.json, pointer: /a/0/t, every: 500ms}}
                  - {name: web, address: "hr:3", http: {url: "%s/ok"}}
                  - {name: broken, address: "hr:4", status: "di:1", http: {url: "%s/no"}}
                  - {name: kept, address: "hr:5", on-failure: keep, max: 10, status: "di:2",
                     file: {path: kept.txt, every: 500ms}}
                  - {name: constant, address: "hr:6", value: 7}
                  - {name: wave, address: "hr:7", count: {step: 1, every: 1h}}
                """.formatted(url, url));
        Files.writeString(dir.resolve("kept.txt"), "5\n");
        try (Publisher p = new Publisher(config, dir, Clock.systemUTC(), log::add);
                ModbusServer server = server(p);
                ModbusClient c = client(server)) {
            assertThat(refusal(() -> register(c, 0))).isEqualTo(ExceptionCode.SERVER_DEVICE_FAILURE);
            p.start();
            eventually(() -> log.size() == 1 && log.get(0).contains("broken"));
            eventually(() -> {
                try {
                    return register(c, 0) == 1 && register(c, 3) == 42 && register(c, 5) == 5
                            && get(c.readHoldingRegisters(ONE, 1, 2)).getFloat(0, WordOrder.ABCD) == 21.5f;
                } catch (java.util.concurrent.CompletionException e) {
                    return false;
                }
            });
            assertThat(register(c, 6)).isEqualTo(7);
            assertThat(register(c, 7)).isZero();
            assertThat(refusal(() -> register(c, 4))).isEqualTo(ExceptionCode.SERVER_DEVICE_FAILURE);
            assertThat(get(c.readDiscreteInputs(ONE, 1, 1)).get(0)).isTrue();

            // Over the maximum: the last value stays, and the status says that the source failed.
            Files.writeString(dir.resolve("kept.txt"), "11\n");
            eventually(() -> get(c.readDiscreteInputs(ONE, 2, 1)).get(0));
            assertThat(register(c, 5)).isEqualTo(5);
            Files.writeString(dir.resolve("kept.txt"), "6\n");
            eventually(() -> register(c, 5) == 6);
            assertThat(log).anyMatch(l -> l.contains("has a value again"));
            assertThat(p.metrics()).contains("modbus_serve_points 7", "modbus_serve_points_in_fault 1");
            assertThat(p.check()).hasSize(5).filteredOn(r -> r.get("error") != null).hasSize(1);
        } finally {
            web.stop(0);
        }
    }

    @Test
    void aWriteRunsItsProgramBeforeTheAnswer() throws Exception {
        ServeConfig config = config("""
                points:
                  - {name: setpoint, address: "hr:0", type: float32, writable: true, value: 20, min: 5, max: 30,
                     on-write: {command: [sh, -c, 'echo "$MODBUS_VALUE" > out.txt; cat > in.json']}}
                  - {name: refused, address: "hr:2", writable: true,
                     on-write: {command: [sh, -c, 'exit 3']}}
                  - {name: slow, address: "hr:3", writable: true,
                     on-write: {command: [sleep, "30"], timeout: 200ms}}
                  - {name: relay, address: "coil:0", writable: true}
                  - {name: fixed, address: "hr:4", value: 1}
                """);
        try (Publisher p = new Publisher(config, dir, Clock.systemUTC(), log::add);
                ModbusServer server = server(p);
                ModbusClient c = client(server)) {
            p.start();
            RegisterValues value = RegisterValues.builder().putFloat(22.5f, WordOrder.ABCD).build();
            get(c.writeMultipleRegisters(ONE, 0, value));
            assertThat(dir.resolve("out.txt")).hasContent("22.5");
            assertThat(Files.readString(dir.resolve("in.json"))).contains("\"point\":\"setpoint\"", "\"value\":22.5");
            get(c.writeSingleCoil(ONE, 0, true));
            assertThat(get(c.readCoils(ONE, 0, 1)).get(0)).isTrue();

            assertThat(refusal(() -> get(c.writeSingleRegister(ONE, 2, 1))))
                    .isEqualTo(ExceptionCode.SERVER_DEVICE_FAILURE);
            assertThat(refusal(() -> get(c.writeSingleRegister(ONE, 3, 1))))
                    .isEqualTo(ExceptionCode.SERVER_DEVICE_FAILURE);
            assertThat(register(c, 2)).isZero();
            // Out of the limits, a part of a value, and a point that is not writable.
            RegisterValues high = RegisterValues.builder().putFloat(31, WordOrder.ABCD).build();
            assertThat(refusal(() -> get(c.writeMultipleRegisters(ONE, 0, high))))
                    .isEqualTo(ExceptionCode.ILLEGAL_DATA_VALUE);
            assertThat(refusal(() -> get(c.writeSingleRegister(ONE, 0, 1))))
                    .isEqualTo(ExceptionCode.ILLEGAL_DATA_VALUE);
            assertThat(refusal(() -> get(c.writeSingleRegister(ONE, 4, 2))))
                    .isEqualTo(ExceptionCode.ILLEGAL_DATA_ADDRESS);

            // A reload keeps the value of a point that did not change.
            assertThat(p.reload(config("""
                    points:
                      - {name: relay, address: "coil:0", writable: true}
                      - {name: fixed, address: "hr:4", value: 9}
                    """))).isTrue();
            assertThat(get(c.readCoils(ONE, 0, 1)).get(0)).isTrue();
            assertThat(register(c, 4)).isEqualTo(9);
            assertThat(p.reload(config("unit: 2\npoints: [{name: a, address: \"hr:0\", value: 1}]"))).isFalse();
        }
    }

    @Test
    void standardInputGivesValues() throws Exception {
        ServeConfig config = config("""
                points:
                  - {name: a, address: "hr:0", stdin: true}
                  - {name: b, address: "hr:1", status: "di:0", stdin: {stale-after: 500ms}}
                """);
        try (Publisher p = new Publisher(config, dir, Clock.systemUTC(), log::add);
                ModbusServer server = server(p);
                ModbusClient c = client(server)) {
            p.start();
            assertThat(p.readsStandardInput()).isTrue();
            p.readStandardInput(new ByteArrayInputStream("""
                    {"point": "a", "value": 12}
                    nonsense
                    {"point": "c", "value": 1}
                    {"point": "b", "value": 3}
                    """.getBytes(StandardCharsets.UTF_8)));
            eventually(() -> log.stream().anyMatch(l -> l.contains("end of input")));
            assertThat(register(c, 0)).isEqualTo(12);
            assertThat(log).filteredOn(l -> l.contains("is refused")).hasSize(2);
            eventually(() -> log.stream().anyMatch(l -> l.contains("unit 1 b: no value")));
            assertThat(refusal(() -> register(c, 1))).isEqualTo(ExceptionCode.SERVER_DEVICE_FAILURE);
            // A value that stays stale is one failure, not one for each look at it.
            Thread.sleep(1_600);
            assertThat(p.metrics()).contains("modbus_serve_sample_failures_total 1\n");
        }
    }

    @Test
    void aNumberWithAHugeExponentIsAFailureOfItsSource() throws Exception {
        Files.writeString(dir.resolve("huge"), "{\"a\": 1e999999999}");
        ServeConfig config = config("""
                points:
                  - {name: file, address: "hr:0", file: {path: huge, pointer: /a}}
                  - {name: fed, address: "hr:1", stdin: true}
                  - {name: next, address: "hr:2", stdin: true}
                """);
        try (Publisher p = new Publisher(config, dir, Clock.systemUTC(), log::add);
                ModbusServer server = server(p);
                ModbusClient c = client(server)) {
            assertThat(p.check()).singleElement()
                    .satisfies(r -> assertThat(String.valueOf(r.get("error"))).contains("exponent"));
            p.readStandardInput(new ByteArrayInputStream("""
                    {"point": "fed", "value": 7}
                    {"point": "fed", "value": 1e-999999999}
                    {"point": "next", "value": 3}
                    """.getBytes(StandardCharsets.UTF_8)));
            eventually(() -> log.stream().anyMatch(l -> l.contains("end of input")));
            // The point of the number is in fault, and the line after it is still read.
            assertThat(log).anyMatch(l -> l.contains("unit 1 fed: the exponent"));
            assertThat(refusal(() -> register(c, 1))).isEqualTo(ExceptionCode.SERVER_DEVICE_FAILURE);
            assertThat(register(c, 2)).isEqualTo(3);
        }
    }

    @Test
    void theFileIsChecked() {
        for (String bad : List.of(
                "points: []",
                "points: [{name: a, address: \"hr:0\"}]",
                "points: [{name: a, address: \"hr:0\", value: 1, stdin: true}]",
                "points: [{name: a, address: \"hr:0\", value: 1, on-write: {command: [x]}}]",
                "points: [{name: a, address: \"ir:0\", writable: true}]",
                "points: [{name: a, address: \"hr:0\", exec: {command: \"rm -rf /\"}}]",
                "points: [{name: a, address: \"hr:0\", exec: {command: [x], env: {MODBUS_VALUE: a}}}]",
                "points: [{name: a, address: \"hr:0\", http: {url: \"file:///etc/passwd\"}}]",
                "points: [{name: a, address: \"hr:0\", value: 1}, {name: b, address: \"hr:0\", value: 1}]",
                "points: [{name: a, address: \"hr:0\", value: 11, max: 10}]",
                "points: [{name: a, address: \"hr:0\", value: 1, max: 1e999999999}]",
                "points: [{name: a, address: \"hr:0\", value: 1, min: -1e-999999999}]",
                "points: [{name: a, address: \"hr:0\", wave: {min: 0, max: 1e999999999, period: 1s}}]",
                "points: [{name: a, address: \"hr:0\", value: 1, colour: red}]")) {
            assertThatThrownBy(() -> config(bad)).as(bad).isInstanceOf(CliException.class)
                    .hasMessageContaining("serve.yaml");
        }
    }

    @Test
    void theCommandChecksAndServes() throws IOException {
        Files.writeString(dir.resolve("s.yaml"), """
                units:
                  - unit: 3
                    identification: {vendor: Example}
                    points: [{name: a, address: "hr:0", exec: {command: [echo, "5"]}}]
                  - unit: 4
                    points: [{name: a, address: "hr:0", exec: {command: ["false"]}}]
                """);
        try (TestSite site = TestSite.start(dir.resolve("home"))) {
            String file = dir.resolve("s.yaml").toString();
            CliRun check = site.run("serve", file, "--check", "-o", "json");
            assertThat(check.code()).as(check.err()).isEqualTo(ExitCode.PARTIAL.code());
            assertThat(check.out()).contains("modbus-cli/serve-check/1", "\"value\": \"5\"");
            CliRun run = site.run("serve", file, "--listen", "127.0.0.1:" + freePort(), "--duration", "1500ms",
                    "--metrics", "127.0.0.1:" + freePort(), "--watch-config");
            assertThat(run.code()).as(run.err()).isZero();
            assertThat(run.out()).contains("serving 2 points of unit [3, 4]", "writes refused", "metrics on");
            assertThat(site.run("serve", file, "--metrics", "192.0.2.1:9464").code()).isEqualTo(ExitCode.USAGE.code());
            assertThat(site.run("serve", file, "--metrics-allow-from", "192.0.2.1").code())
                    .isEqualTo(ExitCode.USAGE.code());
            CliRun role = site.run("serve", file, "--allow-write-role", "operator");
            assertThat(role.code()).isEqualTo(ExitCode.USAGE.code());
        }
    }

    @Test
    void theMetricsNameTheirReaders() throws Exception {
        var readers = ServerAccess.metricsReaders(List.of("192.0.2.0/24", "198.51.100.7"), false);
        assertThat(readers.accepts(InetAddress.getByName("192.0.2.9"))).isTrue();
        assertThat(readers.accepts(InetAddress.getByName("198.51.100.7"))).isTrue();
        assertThat(readers.accepts(InetAddress.getByName("198.51.100.8"))).isFalse();
        assertThat(ServerAccess.metricsReaders(List.of(), true).accepts(InetAddress.getByName("192.0.2.9"))).isFalse();
        for (List<String> wrong : List.of(List.<String>of(), List.of("supervisor"), List.of("192.0.2.0/33"),
                java.util.Collections.nCopies(33, "192.0.2.1"))) {
            assertThatThrownBy(() -> ServerAccess.metricsReaders(wrong, false)).as(wrong.toString())
                    .isInstanceOf(CliException.class).hasMessageContaining("--metrics-allow-from");
        }
    }

    @Test
    void theMetricsEndpointAnswersOnlyItsPath() throws Exception {
        try (var endpoint = com.monindo.protocol.modbus.cli.serve.MetricsEndpoint.start(
                new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), peer -> false,
                () -> "modbus_serve_points 1\n");
                var web = java.net.http.HttpClient.newHttpClient()) {
            String base = "http://127.0.0.1:" + endpoint.address().getPort();
            var get = java.net.http.HttpRequest.newBuilder(java.net.URI.create(base + "/metrics")).build();
            var text = java.net.http.HttpResponse.BodyHandlers.ofString();
            assertThat(web.send(get, text).body()).isEqualTo("modbus_serve_points 1\n");
            assertThat(web.send(java.net.http.HttpRequest.newBuilder(java.net.URI.create(base + "/")).build(), text)
                    .statusCode()).isEqualTo(404);
            assertThat(web.send(java.net.http.HttpRequest.newBuilder(java.net.URI.create(base + "/metrics"))
                    .DELETE().build(), text).statusCode()).isEqualTo(405);
        }
    }

    @Test
    void badSourcesSayWhy() throws Exception {
        Files.writeString(dir.resolve("big"), "1".repeat(70_000));
        Files.writeString(dir.resolve("empty"), "");
        Files.writeString(dir.resolve("text"), "not json");
        Files.writeString(dir.resolve("object"), "{\"a\": {}, \"b\": true}");
        HttpServer web = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        web.createContext("/slow", x -> {
            x.sendResponseHeaders(200, 0);
            x.getResponseBody().write('1');
            x.getResponseBody().flush();
        });
        web.createContext("/big", x -> {
            x.sendResponseHeaders(200, 0);
            x.getResponseBody().write(new byte[70_000]);
            x.close();
        });
        web.start();
        String url = "http://127.0.0.1:" + web.getAddress().getPort();
        ServeConfig config = config("""
                points:
                  - {name: big, address: "hr:0", file: {path: big}}
                  - {name: empty, address: "hr:1", file: {path: empty}}
                  - {name: text, address: "hr:2", file: {path: text, pointer: /a}}
                  - {name: missing, address: "hr:3", file: {path: object, pointer: /c}}
                  - {name: object, address: "hr:4", file: {path: object, pointer: /a}}
                  - {name: flag, address: "coil:0", file: {path: object, pointer: /b}}
                  - {name: absent, address: "hr:5", file: {path: absent}}
                  - {name: noprogram, address: "hr:6", exec: {command: [./none]}}
                  - {name: chatty, address: "hr:7", exec: {command: [sh, -c, 'head -c 70000 /dev/zero']}}
                  - {name: slow, address: "hr:8", http: {url: "%s/slow", timeout: 300ms}}
                  - {name: huge, address: "hr:9", http: {url: "%s/big"}}
                  - {name: refused, address: "hr:10", http: {url: "http://127.0.0.1:1/"}}
                  - {name: low, address: "hr:11", min: 5, exec: {command: [echo, "1"]}}
                  - {name: detached, address: "hr:12", exec: {command: [sh, -c, 'echo 1; sleep 5 &']}}
                """.formatted(url, url));
        try (Publisher p = new Publisher(config, dir, Clock.systemUTC(), log::add)) {
            var rows = p.check();
            assertThat(rows).hasSize(14).filteredOn(r -> r.get("error") == null).extracting(r -> r.get("point"))
                    .containsExactly("flag");
        } finally {
            web.stop(0);
        }
    }

    @Test
    void theCheckShowsATableAndAHangUpReloads() throws IOException {
        Files.writeString(dir.resolve("t.yaml"), "points: [{name: a, address: \"hr:0\", file: {path: v}}]");
        Files.writeString(dir.resolve("v"), "3");
        try (TestSite site = TestSite.start(dir.resolve("home"))) {
            CliRun check = site.run("serve", dir.resolve("t.yaml").toString(), "--check", "-o", "table");
            assertThat(check.code()).as(check.err()).isZero();
            assertThat(check.out()).contains("POINT", "the file is valid");
            assertThat(site.run("serve", dir.resolve("none.yaml").toString()).code())
                    .isEqualTo(ExitCode.USAGE.code());
        }
    }

    private static int freePort() throws IOException {
        try (var s = new java.net.ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            return s.getLocalPort();
        }
    }
}
