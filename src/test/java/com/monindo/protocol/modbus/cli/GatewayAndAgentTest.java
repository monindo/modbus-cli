package com.monindo.protocol.modbus.cli;

import static org.assertj.core.api.Assertions.assertThat;

import com.monindo.protocol.modbus.CoilValues;
import com.monindo.protocol.modbus.FileRecord;
import com.monindo.protocol.modbus.FileReference;
import com.monindo.protocol.modbus.RegisterValues;
import com.monindo.protocol.modbus.UnitId;
import com.monindo.protocol.modbus.cli.mcp.McpServer;
import com.monindo.protocol.modbus.client.ModbusClient;
import com.monindo.protocol.modbus.server.ConnectionPolicy;
import com.monindo.protocol.modbus.server.ModbusServer;
import com.monindo.protocol.modbus.server.RequestPolicy;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PipedInputStream;
import java.io.PipedOutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

/** The gateway, the test certificates, the writes of an agent and the web explorer. */
class GatewayAndAgentTest {

    @TempDir
    Path dir;

    /** A command that runs until the test closes it. */
    private record Running(Thread thread, StringWriter out, StringWriter err) implements AutoCloseable {

        static Running start(Host host, String marker, String... args) throws InterruptedException {
            StringWriter out = new StringWriter();
            StringWriter err = new StringWriter();
            Thread t = Thread.ofPlatform().start(() -> Main.run(args, new PrintWriter(out, true),
                    new PrintWriter(err, true), false, host));
            long end = System.nanoTime() + Duration.ofSeconds(20).toNanos();
            while (!(out.toString() + err).contains(marker) && t.isAlive() && System.nanoTime() < end) {
                Thread.sleep(10);
            }
            assertThat(out.toString() + err).contains(marker);
            return new Running(t, out, err);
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

    private static CliRun expect(TestSite site, int code, String... args) {
        CliRun run = site.run(args);
        assertThat(run.code()).as(String.join(" ", args) + "\n" + run.out() + run.err()).isEqualTo(code);
        return run;
    }

    @Test
    void theGatewayForwardsAndRecordsTheWrites() throws Exception {
        try (TestSite site = TestSite.start(dir); ModbusServer target = ModbusServer
                .tcp(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), new LineFunctionsTest.Device())
                .units(new UnitId(1)).connections(ConnectionPolicy.allowAll()).writes(RequestPolicy.allowAll())
                .build()) {
            target.start();
            int port = freePort();
            String address = "127.0.0.1:" + port;
            try (Running gateway = Running.start(site.host(), "Stop with Ctrl+C", "--tcp",
                    "127.0.0.1:" + target.port(), "gateway", "run", "--listen", address, "--units", "1,9",
                    "--allow-write", "127.0.0.1");
                    ModbusClient client = ModbusClient.tcp("127.0.0.1", port).build()) {
                client.connect().toCompletableFuture().get(10, TimeUnit.SECONDS);
                UnitId one = new UnitId(1);
                Session.await(client.writeSingleRegister(one, 0, 11));
                Session.await(client.writeMultipleRegisters(one, 1, RegisterValues.of(12, 13)));
                Session.await(client.maskWriteRegister(one, 0, 0, 5));
                Session.await(client.writeSingleCoil(one, 0, true));
                assertThat(Session.await(client.readWriteMultipleRegisters(one, 0, 3, 3, RegisterValues.of(14)))
                        .toArray()).containsExactly(0, 0, 0);
                Session.await(client.readHoldingRegisters(one, 3, 1));
                Session.await(client.readCoils(one, 0, 1));
                Session.await(client.writeMultipleCoils(one, 0, CoilValues.of(true, false)));
                Session.await(client.readInputRegisters(one, 0, 2));
                Session.await(client.readDiscreteInputs(one, 0, 2));
                Session.await(client.writeFileRecord(one, List.of(new FileRecord(1, 0, RegisterValues.of(7, 8)))));
                assertThat(Session.await(client.readFileRecord(one, List.of(new FileReference(1, 0, 2))))
                        .get(0).toArray()).containsExactly(7, 8);
                assertThat(Session.await(client.readFifoQueue(one, 0)).toArray()).containsExactly(5, 6);
                // The device has no identification.
                expect(site, 0, "--tcp", address, "-u", "1", "identify");
                // The target does not answer unit 9.
                assertThat(expect(site, 4, "--tcp", address, "-u", "9", "read", "hr:0").out()).contains("Exception 11");
            }
            assertThat(Files.readString(dir.resolve("state/audit.jsonl")))
                    .contains("\"via\":\"gateway\"", "\"function\":23", "\"sent\":[12,13]", "\"result\":\"ok\"");

            String locked = "127.0.0.1:" + freePort();
            try (Running gateway = Running.start(site.host(), "every write refused", "--tcp",
                    "127.0.0.1:" + target.port(), "gateway", "run", "--listen", locked, "--units", "1")) {
                expect(site, 4, "--tcp", locked, "-u", "1", "write", "hr:0", "1", "--yes");
                expect(site, 0, "--tcp", locked, "-u", "1", "read", "hr:0");
            }
            // A gateway to a device with identification gives it on.
            String identified = "127.0.0.1:" + freePort();
            try (Running gateway = Running.start(site.host(), "Stop with Ctrl+C", "--tcp", site.address(), "gateway",
                    "run", "--listen", identified, "--units", "1")) {
                assertThat(expect(site, 0, "--tcp", identified, "-u", "1", "identify").out()).contains("ACME");
                expect(site, 4, "--tcp", identified, "-u", "1", "read", "hr:500");
            }
            String to = "127.0.0.1:" + target.port();
            expect(site, 5, "--tcp", to, "--read-only", "gateway", "run", "--units", "1", "--allow-write",
                    "127.0.0.1");
            expect(site, 2, "--tcp", to, "gateway", "run", "--units", "0");
            expect(site, 2, "--tcp", to, "gateway", "run", "--units", "1", "--allow-write-role", "operator");
            expect(site, 2, "gateway");
        }
    }

    /** The writes go one at a time. The clients that wait must not hold the threads that bring the answers. */
    @Test
    @Timeout(60)
    void theGatewayTakesTheWritesOfSeveralClientsAtOnce() throws Exception {
        try (TestSite site = TestSite.start(dir); ModbusServer target = ModbusServer
                .tcp(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), new LineFunctionsTest.Device())
                .units(new UnitId(1)).connections(ConnectionPolicy.allowAll()).writes(RequestPolicy.allowAll())
                .build()) {
            target.start();
            int port = freePort();
            List<ModbusClient> clients = new ArrayList<>();
            try (Running gateway = Running.start(site.host(), "Stop with Ctrl+C", "--tcp",
                    "127.0.0.1:" + target.port(), "gateway", "run", "--listen", "127.0.0.1:" + port, "--units", "1",
                    "--allow-write", "127.0.0.1")) {
                for (int i = 0; i < 8; i++) {
                    ModbusClient client = ModbusClient.tcp("127.0.0.1", port)
                            .requestTimeout(Duration.ofSeconds(10)).build();
                    clients.add(client);
                    client.connect().toCompletableFuture().get(10, TimeUnit.SECONDS);
                }
                List<CompletableFuture<Void>> writes = new ArrayList<>();
                for (int round = 0; round < 10; round++) {
                    for (ModbusClient client : clients) {
                        writes.add(client.writeSingleRegister(new UnitId(1), 0, round).toCompletableFuture());
                    }
                }
                for (CompletableFuture<Void> write : writes) {
                    write.get(20, TimeUnit.SECONDS);
                }
            } finally {
                clients.forEach(ModbusClient::close);
            }
            assertThat(Files.readAllLines(dir.resolve("state/audit.jsonl"))).hasSize(80)
                    .allMatch(line -> line.contains("\"result\":\"ok\""));
        }
    }

    @Test
    void theTestCertificatesCarryTheRole() throws Exception {
        try (TestSite site = TestSite.start(dir)) {
            expect(site, 0, "tls", "cert", "certs", "--server", "localhost", "--server", "127.0.0.1", "--client",
                    "operator=operator", "--client", "viewer");
            // The authority is used again; no file is replaced.
            expect(site, 0, "tls", "cert", "certs", "--client", "other", "-o", "table");
            expect(site, 2, "tls", "cert", "certs", "--client", "viewer");
            expect(site, 2, "tls", "cert", "certs");
            expect(site, 2, "tls", "cert", "certs", "--client", "ca");
            expect(site, 2, "tls", "cert", "certs", "--client", "x", "--client", "x");
            expect(site, 2, "tls", "cert", "certs", "--server", "no name");
            expect(site, 2, "tls", "cert", "certs", "--client", "x", "--days", "0");
            expect(site, 2, "tls");

            String address = "localhost:" + freePort();
            try (Running sim = Running.start(site.host(), "simulating", "--tls-files", "certs/server-tls.yaml",
                    "sim", "--listen", address.replace("localhost", "127.0.0.1"), "--allow-write-role", "operator")) {
                expect(site, 0, "--tls", address, "--tls-files", "certs/operator-tls.yaml", "-u", "1", "write",
                        "hr:0", "7", "--yes");
                assertThat(expect(site, 0, "--tls", address, "--tls-files", "certs/viewer-tls.yaml", "-u", "1",
                        "read", "hr:0").out()).contains("\"value\": 7");
                expect(site, 4, "--tls", address, "--tls-files", "certs/viewer-tls.yaml", "-u", "1", "write", "hr:0",
                        "8", "--yes");
            }
            String secure = "localhost:" + freePort();
            try (Running gateway = Running.start(site.host(), "Stop with Ctrl+C", "--tcp", site.address(), "gateway",
                    "run", "--listen", secure.replace("localhost", "127.0.0.1"), "--units", "1", "--listen-tls",
                    "certs/server-tls.yaml", "--allow-write-role", "operator")) {
                expect(site, 0, "--tls", secure, "--tls-files", "certs/operator-tls.yaml", "-u", "1", "write", "hr:1",
                        "4", "--yes");
            }
        }
    }

    private void profile(TestSite site) throws IOException {
        site.file("config/sites/plant.yaml", """
                target: {tcp: "%s"}
                unit: 1
                points:
                  - {name: setpoint, address: "hr:1"}
                  - {name: other, address: "hr:2"}
                mcp:
                  writable:
                    - {point: setpoint, min: 0, max: 100}
                """.formatted(site.address()));
    }

    private static String write(int id, String point, int value, String extra) {
        return "{\"jsonrpc\":\"2.0\",\"id\":" + id + ",\"method\":\"tools/call\",\"params\":{\"name\":\"write\","
                + "\"arguments\":{\"point\":\"" + point + "\",\"values\":[\"" + value + "\"]}" + extra + "}}";
    }

    /** A running {@code mcp}, with a client that sends a line and waits for the next one. */
    private static final class Agent implements AutoCloseable {
        private final PipedOutputStream to = new PipedOutputStream();
        private final BlockingQueue<String> from = new LinkedBlockingQueue<>();
        private final Thread thread;

        Agent(Host host, String... args) throws IOException {
            PipedInputStream in = new PipedInputStream(to, 1 << 16);
            PrintWriter out = new PrintWriter(new java.io.Writer() {
                private final StringBuilder line = new StringBuilder();

                @Override
                public void write(char[] buffer, int off, int len) {
                    line.append(buffer, off, len);
                    for (int end = line.indexOf("\n"); end >= 0; end = line.indexOf("\n")) {
                        from.add(line.substring(0, end));
                        line.delete(0, end + 1);
                    }
                }

                @Override
                public void flush() {
                }

                @Override
                public void close() {
                }
            }, true);
            thread = Thread.ofPlatform().start(() -> Main.run(args, out, new PrintWriter(new StringWriter()), false,
                    host.withStdin(in)));
        }

        void send(String line) throws IOException {
            to.write((line + "\n").getBytes(StandardCharsets.UTF_8));
            to.flush();
        }

        String next() throws InterruptedException {
            String line = from.poll(20, TimeUnit.SECONDS);
            assertThat(line).isNotNull();
            return line;
        }

        String ask(String line) throws IOException, InterruptedException {
            send(line);
            return next();
        }

        @Override
        public void close() throws IOException, InterruptedException {
            to.close();
            thread.join(Duration.ofSeconds(20));
        }
    }

    private static final String INITIALIZE = "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"initialize\",\"params\":"
            + "{\"capabilities\":{%s}}}";

    /** The device has function 16 only: the option of the server and the key of the profile reach the write tool. */
    @Test
    void anAgentWritesWithTheFunctionOfTheDevice() throws Exception {
        try (TestSite site = TestSite.start(dir)) {
            site.absent.add(6);
            profile(site);
            try (Agent agent = new Agent(site.host(), "--site", "plant", "mcp", "--allow-write")) {
                agent.ask(INITIALIZE.formatted(""));
                assertThat(agent.ask(write(3, "setpoint", 55, ""))).contains("\"isError\":true", "--register-writes");
            }
            try (Agent agent = new Agent(site.host(), "--site", "plant", "--register-writes", "multiple", "mcp",
                    "--allow-write")) {
                agent.ask(INITIALIZE.formatted(""));
                assertThat(agent.ask(write(3, "setpoint", 56, ""))).contains("\"isError\":false");
            }
            Path file = dir.resolve("config/sites/plant.yaml");
            Files.writeString(file, Files.readString(file) + "register-writes: multiple\n");
            try (Agent agent = new Agent(site.host(), "--site", "plant", "mcp", "--allow-write")) {
                agent.ask(INITIALIZE.formatted(""));
                assertThat(agent.ask(write(3, "setpoint", 57, ""))).contains("\"isError\":false");
            }
            assertThat(site.writes).containsExactly(6, 16, 16);
        }
    }

    @Test
    void anAgentWritesOnlyWhatTheProfileLists() throws Exception {
        try (TestSite site = TestSite.start(dir)) {
            profile(site);
            try (Agent agent = new Agent(site.host(), "--site", "plant", "mcp", "--allow-write")) {
                agent.ask(INITIALIZE.formatted(""));
                assertThat(agent.ask("{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"tools/list\"}"))
                        .contains("\"write\"", "\"destructiveHint\":true");
                assertThat(agent.ask(write(3, "setpoint", 55, ""))).contains("\"isError\":false", "modbus-cli/write/1");
                assertThat(agent.ask(write(4, "setpoint", 500, ""))).contains("outside the min and max");
                assertThat(agent.ask(write(5, "other", 1, ""))).contains("not in its mcp.writable list");
                assertThat(agent.ask(write(6, "hr:1", 1, ""))).contains("\"isError\":true");
            }
            assertThat(Files.readString(dir.resolve("state/audit.jsonl"))).contains("\"via\":\"mcp\"")
                    .doesNotContain("\"sent\":[500]");
            expect(site, 2, "--site", "plant", "mcp", "--validate-each-write");
            expect(site, 2, "--site", "plant", "-u", "1", "mcp", "--allow-write");
            expect(site, 2, "--site", "plant", "mcp", "--allow-write", "--yes");
            expect(site, 2, "--site", "plant", "--read-only", "mcp", "--allow-write");
            expect(site, 2, "mcp", "--allow-write");
        }
    }

    @Test
    void thePersonConfirmsEachWriteInTheOlderVersion() throws Exception {
        try (TestSite site = TestSite.start(dir)) {
            profile(site);
            try (Agent agent = new Agent(site.host(), "--site", "plant", "mcp", "--allow-write",
                    "--validate-each-write")) {
                agent.ask(INITIALIZE.formatted("\"elicitation\":{}"));
                assertThat(agent.ask(write(2, "setpoint", 20, ""))).contains("elicitation/create", "items before");
                agent.send("{\"jsonrpc\":\"2.0\",\"id\":9,\"method\":\"ping\"}");
                assertThat(agent.next()).contains("\"id\":9");
                assertThat(agent.ask("{\"jsonrpc\":\"2.0\",\"id\":\"modbus-confirm-1\",\"result\":{\"action\":"
                        + "\"accept\",\"content\":{\"confirm\":true}}}")).contains("\"isError\":false");
                agent.ask(write(3, "setpoint", 30, ""));
                assertThat(agent.ask("{\"jsonrpc\":\"2.0\",\"id\":\"modbus-confirm-2\",\"result\":{\"action\":"
                        + "\"decline\"}}")).contains("not confirmed");
            }
            try (Agent agent = new Agent(site.host(), "--site", "plant", "mcp", "--allow-write",
                    "--validate-each-write")) {
                agent.ask(INITIALIZE.formatted(""));
                assertThat(agent.ask(write(2, "setpoint", 40, ""))).contains("cannot ask", "Nothing was sent");
            }
            assertThat(expect(site, 0, "--site", "plant", "read", "setpoint").out()).contains("\"value\": 20");
        }
    }

    @Test
    void thePersonConfirmsEachWriteInTheNewVersion() throws Exception {
        try (TestSite site = TestSite.start(dir)) {
            profile(site);
            String meta = ",\"_meta\":{\"io.modelcontextprotocol/protocolVersion\":\"2026-07-28\","
                    + "\"io.modelcontextprotocol/clientCapabilities\":{\"elicitation\":{}}}";
            String accept = ",\"inputResponses\":{\"confirm\":{\"action\":\"accept\",\"content\":{\"confirm\":true}}}";
            try (Agent agent = new Agent(site.host(), "--site", "plant", "mcp", "--allow-write",
                    "--validate-each-write")) {
                String first = agent.ask(write(1, "setpoint", 20, meta));
                assertThat(first).contains("input_required", "requestState");
                Matcher m = Pattern.compile("\"requestState\":\"([0-9a-f]+)\"").matcher(first);
                assertThat(m.find()).isTrue();
                String state = ",\"requestState\":\"" + m.group(1) + "\"";
                assertThat(agent.ask(write(2, "setpoint", 20, meta + state + accept))).contains("\"isError\":false");
                // A state is used once.
                assertThat(agent.ask(write(3, "setpoint", 20, meta + state + accept))).contains("refused");

                String second = agent.ask(write(4, "setpoint", 30, meta));
                m = Pattern.compile("\"requestState\":\"([0-9a-f]+)\"").matcher(second);
                assertThat(m.find()).isTrue();
                state = ",\"requestState\":\"" + m.group(1) + "\"";
                // Other arguments than those that the person saw.
                assertThat(agent.ask(write(5, "setpoint", 31, meta + state + accept))).contains("refused");
                assertThat(agent.ask(write(6, "other", 1, meta))).contains("not in its mcp.writable list");
            }
            assertThat(expect(site, 0, "--site", "plant", "read", "setpoint").out()).contains("\"value\": 20");
        }
    }

    @Test
    void theExplorerAsksBeforeEachChange() throws Exception {
        try (TestSite site = TestSite.start(dir)) {
            profile(site);
            try (Running ui = Running.start(site.host(), "Stop with Ctrl+C", "--site", "plant", "ui");
                    HttpClient http = HttpClient.newHttpClient()) {
                URI url = URI.create(ui.out().toString().strip());
                String base = "http://" + url.getAuthority();
                assertThat(get(http, base + "/", null).statusCode()).isEqualTo(401);
                assertThat(get(http, base + "/?token=00", null).statusCode()).isEqualTo(401);
                HttpResponse<String> login = get(http, url.toString(), null);
                assertThat(login.statusCode()).isEqualTo(303);
                String cookie = login.headers().firstValue("Set-Cookie").orElseThrow().split(";")[0];
                assertThat(get(http, base + "/", cookie).body()).contains("modbus explorer");
                assertThat(get(http, base + "/app.js", cookie).statusCode()).isEqualTo(200);
                assertThat(get(http, base + "/api/info", cookie).body()).contains("\"site\":\"plant\"", "setpoint");
                assertThat(get(http, base + "/nothing", cookie).statusCode()).isEqualTo(404);
                assertThat(foreignHost(url.getPort(), cookie)).contains("421");

                assertThat(post(http, base, "/api/call", "http://evil.example", cookie, "{}").statusCode())
                        .isEqualTo(403);
                assertThat(post(http, base, "/api/call", base, cookie,
                        "{\"tool\":\"read\",\"arguments\":{\"points\":[\"setpoint\"]}}").body())
                        .contains("modbus-cli/read/1");
                assertThat(post(http, base, "/api/call", base, cookie, "{\"tool\":\"write\"}").statusCode())
                        .isEqualTo(400);
                assertThat(post(http, base, "/api/call", base, cookie,
                        "{\"tool\":\"read\",\"arguments\":{\"file\":\"x\"}}").statusCode()).isEqualTo(400);
                assertThat(post(http, base, "/api/call", base, cookie, "no").statusCode()).isEqualTo(400);
                assertThat(post(http, base, "/api/other", base, cookie, "{}").statusCode()).isEqualTo(404);
                assertThat(post(http, base, "/api/plan", base, cookie, "{\"point\":\"setpoint\"}").statusCode())
                        .isEqualTo(400);

                String write = "{\"point\":\"setpoint\",\"value\":\"42\",\"unit\":1}";
                String plan = plan(post(http, base, "/api/plan", base, cookie, write).body());
                assertThat(post(http, base, "/api/send", base, cookie, plan).body()).contains("\"code\":0");
                assertThat(post(http, base, "/api/send", base, cookie, plan).statusCode()).isEqualTo(410);
                String cancelled = plan(post(http, base, "/api/plan", base, cookie, write).body());
                post(http, base, "/api/cancel", base, cookie, cancelled);
                assertThat(post(http, base, "/api/send", base, cookie, cancelled).statusCode()).isEqualTo(410);
                // The value before changes between the plan and the send.
                String stale = plan(post(http, base, "/api/plan", base, cookie, write).body());
                expect(site, 0, "--site", "plant", "write", "setpoint", "43", "--yes");
                assertThat(post(http, base, "/api/send", base, cookie, stale).body()).contains("not sent");
                // A value that looks like an option stays a value.
                assertThat(post(http, base, "/api/plan", base, cookie,
                        "{\"point\":\"setpoint\",\"value\":\"--yes\"}").body()).doesNotContain("\"plan\"");
            }
            assertThat(Files.readString(dir.resolve("state/audit.jsonl"))).contains("\"via\":\"ui\"");
            expect(site, 2, "--site", "plant", "ui", "--listen", "192.0.2.1:8080");
            expect(site, 2, "--site", "plant", "ui", "--yes");
            expect(site, 0, "--site", "plant", "ui", "--duration", "1s");
            assertThat(Optional.of(site.run("ui").code())).contains(2);
        }
    }

    private static String plan(String body) {
        Matcher m = Pattern.compile("\"plan\":\"([0-9a-f]+)\"").matcher(body);
        assertThat(m.find()).as(body).isTrue();
        return "{\"plan\":\"" + m.group(1) + "\"}";
    }

    private static HttpResponse<String> get(HttpClient http, String uri, String cookie) throws Exception {
        HttpRequest.Builder r = HttpRequest.newBuilder(URI.create(uri));
        if (cookie != null) {
            r.header("Cookie", cookie);
        }
        return http.send(r.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static HttpResponse<String> post(HttpClient http, String base, String path, String origin, String cookie,
            String body) throws Exception {
        return http.send(HttpRequest.newBuilder(URI.create(base + path)).header("Cookie", cookie)
                .header("Origin", origin).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
    }

    /** The status line of a request with another Host, as after DNS rebinding. */
    private static String foreignHost(int port, String cookie) throws IOException {
        try (Socket s = new Socket(InetAddress.getLoopbackAddress(), port)) {
            s.getOutputStream().write(("GET / HTTP/1.1\r\nHost: evil.example\r\nCookie: " + cookie
                    + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
            return new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.US_ASCII))
                    .readLine();
        }
    }
}
