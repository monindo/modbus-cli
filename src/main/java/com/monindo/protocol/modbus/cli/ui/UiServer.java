package com.monindo.protocol.modbus.cli.ui;

import com.monindo.protocol.modbus.cli.CommandRunner;
import com.monindo.protocol.modbus.cli.PendingChanges;
import com.monindo.protocol.modbus.cli.json.Json;
import com.monindo.protocol.modbus.cli.json.JsonException;
import com.monindo.protocol.modbus.cli.json.JsonReader;
import com.monindo.protocol.modbus.cli.mcp.McpTools;
import com.monindo.protocol.modbus.cli.output.Text;
import com.monindo.protocol.modbus.cli.safety.Confirmer;
import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Inet6Address;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * The HTTP server of {@code modbus ui}: the page of the explorer and its API, on a loopback address only.
 *
 * <p>Each request needs the session cookie, which the address with the token of the start sets. The server refuses a
 * request whose {@code Host} is not its own address (DNS rebinding), and an API request whose {@code Origin} is not
 * its own (cross-site requests). Each API request runs one command of the CLI, as a tool of the MCP server does: the
 * read tools with {@code --read-only}; a write in two steps, a plan that the person confirms in the page, then the
 * send of that plan only. One request runs at a time. Thread-safe.
 */
public final class UiServer implements AutoCloseable {

    /** The tools of the page that only read. */
    public static final Set<String> READ_TOOLS = Set.of("doctor", "identify", "ping", "scan_units", "read", "dump",
            "audit_log");
    /** The most octets of the body of a request. */
    public static final int MAX_BODY = 64 * 1024;
    /** The most plans that wait for the confirmation of the person. */
    public static final int MAX_PLANS = 16;
    /** The longest time that the stop waits for the request that runs, in seconds. */
    static final int STOP_WAIT_SECONDS = 10;
    /** How long a plan stays valid. */
    public static final Duration PLAN_TTL = Duration.ofMinutes(5);
    /** The name of the session cookie. */
    public static final String COOKIE = "modbus-ui";

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final String CSP = "default-src 'none'; script-src 'self'; style-src 'self'; img-src 'self'; "
            + "connect-src 'self'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'";
    private static final JsonReader.Limits LARGE = new JsonReader.Limits(64 << 20, 64, 20_000_000, 1 << 20);
    private static final Map<String, String[]> FILES = Map.of(
            "/", new String[] {"index.html", "text/html; charset=utf-8"},
            "/app.js", new String[] {"app.js", "text/javascript; charset=utf-8"},
            "/app.css", new String[] {"app.css", "text/css; charset=utf-8"});

    /** Runs one command of the CLI. */
    public record Info(String site, String target, String readOnly, String version,
            List<Map<String, Object>> points) {
        /** Copies the list. */
        public Info {
            points = List.copyOf(points);
        }
    }

    private final HttpServer http;
    private final ExecutorService executor;
    private final CommandRunner runner;
    private final Info info;
    private final Consumer<String> trace;
    private final String token;
    private final String self;
    private final Set<String> hosts;
    private final Set<String> origins;
    private final Map<String, byte[]> content = new LinkedHashMap<>();
    private final PendingChanges plans;

    private UiServer(HttpServer http, ExecutorService executor, CommandRunner runner, Info info, Clock clock,
            Consumer<String> trace) throws IOException {
        this.http = http;
        this.executor = executor;
        this.runner = runner;
        this.info = info;
        this.plans = new PendingChanges(clock, PLAN_TTL, MAX_PLANS);
        this.trace = trace;
        byte[] t = new byte[32];
        RANDOM.nextBytes(t);
        this.token = HexFormat.of().formatHex(t);
        int port = http.getAddress().getPort();
        this.self = http.getAddress().getAddress() instanceof Inet6Address
                ? "[" + http.getAddress().getAddress().getHostAddress() + "]"
                : http.getAddress().getAddress().getHostAddress();
        this.hosts = Set.of(self + ":" + port, "localhost:" + port);
        this.origins = Set.of("http://" + self + ":" + port, "http://localhost:" + port);
        for (String[] f : FILES.values()) {
            try (InputStream in = UiServer.class.getResourceAsStream(f[0])) {
                if (in == null) {
                    throw new IOException("the file " + f[0] + " of the page is missing from the jar");
                }
                content.put(f[0], in.readAllBytes());
            }
        }
    }

    /**
     * Starts the server.
     *
     * @param listen a loopback address and a TCP port, 0 for a free port
     * @param runner runs the commands
     * @param info what the page shows of the run
     * @param clock the clock of the plans
     * @param trace the trace lines
     * @return the server, which runs
     * @throws IOException if the port cannot be opened
     * @throws IllegalArgumentException if the address is not a loopback address
     */
    public static UiServer start(InetSocketAddress listen, CommandRunner runner, Info info, Clock clock,
            Consumer<String> trace) throws IOException {
        if (!listen.getAddress().isLoopbackAddress()) {
            throw new IllegalArgumentException("the explorer listens on a loopback address only");
        }
        HttpServer http = HttpServer.create(listen, 16);
        ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
            Thread th = new Thread(r, "modbus-ui");
            th.setDaemon(true);
            return th;
        });
        UiServer server;
        try {
            server = new UiServer(http, executor, runner, info, clock, trace);
        } catch (IOException e) {
            executor.shutdownNow();
            throw e;
        }
        http.createContext("/", server::handle);
        http.setExecutor(executor);
        http.start();
        return server;
    }

    /** The address to open in the browser, with the token of the session. */
    public URI url() {
        return URI.create("http://" + self + ":" + http.getAddress().getPort() + "/?token=" + token);
    }

    /** The address and port where the server listens. */
    public InetSocketAddress address() {
        return http.getAddress();
    }

    /**
     * Stops the server: it stops to accept requests, and lets the request that runs end, for
     * {@value #STOP_WAIT_SECONDS} s at most, so that a confirmed change is sent and written to the audit trail in
     * full. Then it interrupts the request.
     */
    @Override
    public void close() {
        http.stop(0);
        executor.shutdown();
        try {
            if (!executor.awaitTermination(STOP_WAIT_SECONDS, TimeUnit.SECONDS)) {
                executor.shutdownNow();
                trace.accept("ui: a request did not end in " + STOP_WAIT_SECONDS + " s: interrupted");
            }
        } catch (InterruptedException e) {
            executor.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }

    private void handle(HttpExchange ex) throws IOException {
        try (ex) {
            Headers h = ex.getResponseHeaders();
            h.set("Content-Security-Policy", CSP);
            h.set("X-Content-Type-Options", "nosniff");
            h.set("X-Frame-Options", "DENY");
            h.set("Referrer-Policy", "no-referrer");
            h.set("Cache-Control", "no-store");
            h.set("Cross-Origin-Opener-Policy", "same-origin");
            h.set("Cross-Origin-Resource-Policy", "same-origin");
            String host = ex.getRequestHeaders().getFirst("Host");
            if (host == null || !hosts.contains(host)) {
                text(ex, 421, "This server answers only at its own address.");
                return;
            }
            String method = ex.getRequestMethod();
            String path = ex.getRequestURI().getRawPath();
            String query = ex.getRequestURI().getRawQuery();
            if (method.equals("GET") && path.equals("/") && query != null && query.startsWith("token=")) {
                if (!same(query.substring("token=".length()), token)) {
                    text(ex, 401, "The token is not valid. Open the address that modbus ui printed.");
                    return;
                }
                h.set("Set-Cookie", COOKIE + "=" + token + "; Path=/; HttpOnly; SameSite=Strict");
                h.set("Location", "/");
                ex.sendResponseHeaders(303, -1);
                return;
            }
            if (!authenticated(ex)) {
                text(ex, 401, "Open the address that modbus ui printed: it holds the token of the session.");
                return;
            }
            if (method.equals("GET")) {
                String[] f = FILES.get(path);
                if (f != null && query == null) {
                    send(ex, 200, f[1], content.get(f[0]));
                } else if (path.equals("/api/info")) {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("site", info.site());
                    m.put("target", info.target());
                    m.put("readOnly", info.readOnly());
                    m.put("version", info.version());
                    m.put("points", info.points());
                    json(ex, 200, m);
                } else {
                    text(ex, 404, "Not found.");
                }
                return;
            }
            if (!method.equals("POST")) {
                h.set("Allow", "GET, POST");
                text(ex, 405, "Method not allowed.");
                return;
            }
            String origin = ex.getRequestHeaders().getFirst("Origin");
            String site = ex.getRequestHeaders().getFirst("Sec-Fetch-Site");
            if (origin == null || !origins.contains(origin) || (site != null && !site.equals("same-origin"))) {
                text(ex, 403, "Cross-site requests are refused.");
                return;
            }
            String type = ex.getRequestHeaders().getFirst("Content-Type");
            if (type == null || !type.startsWith("application/json")) {
                text(ex, 415, "Send JSON.");
                return;
            }
            byte[] body = ex.getRequestBody().readNBytes(MAX_BODY + 1);
            if (body.length > MAX_BODY) {
                text(ex, 413, "The request is over " + MAX_BODY + " octets.");
                return;
            }
            Map<String, Object> request;
            try {
                request = JsonReader.readObject(new String(body, StandardCharsets.UTF_8));
            } catch (JsonException e) {
                json(ex, 400, Map.of("error", "the request is not JSON: " + e.getMessage()));
                return;
            }
            switch (path) {
                case "/api/call" -> call(ex, request);
                case "/api/plan" -> plan(ex, request);
                case "/api/send" -> sendPlan(ex, request);
                case "/api/cancel" -> {
                    plans.take(request.get("plan"));
                    json(ex, 200, Map.of("cancelled", true));
                }
                default -> text(ex, 404, "Not found.");
            }
        } catch (RuntimeException e) {
            trace.accept("ui: " + Text.oneLine(String.valueOf(e)));
            internalError(ex);
        }
    }

    /** Answers 500, when the answer has not started. */
    private void internalError(HttpExchange ex) {
        try {
            text(ex, 500, "Internal error.");
        } catch (IOException | RuntimeException e) {
            trace.accept("ui: the answer had started: " + Text.oneLine(String.valueOf(e)));
        }
    }

    private boolean authenticated(HttpExchange ex) {
        List<String> cookies = ex.getRequestHeaders().get("Cookie");
        if (cookies == null) {
            return false;
        }
        for (String header : cookies) {
            for (String c : header.split(";")) {
                String t = c.strip();
                if (t.startsWith(COOKIE + "=") && same(t.substring(COOKIE.length() + 1), token)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean same(String given, String expected) {
        return MessageDigest.isEqual(given.getBytes(StandardCharsets.US_ASCII),
                expected.getBytes(StandardCharsets.US_ASCII));
    }

    private void call(HttpExchange ex, Map<String, Object> request) throws IOException {
        Optional<McpTools.Tool> tool = request.get("tool") instanceof String n && READ_TOOLS.contains(n)
                ? McpTools.find(n) : Optional.empty();
        if (tool.isEmpty()) {
            json(ex, 400, Map.of("error", "unknown tool"));
            return;
        }
        List<String> line;
        try {
            line = McpTools.arguments(tool.get(), request.get("arguments"));
        } catch (IllegalArgumentException e) {
            json(ex, 400, Map.of("error", "invalid arguments: " + e.getMessage()));
            return;
        }
        json(ex, 200, outcome(runner.run(line)));
    }

    /** The command line of a write of the page: a point and a value, never an option of their own. */
    private static List<String> write(Map<String, Object> request) {
        if (!(request.get("point") instanceof String point) || !(request.get("value") instanceof String value)
                || point.isBlank() || value.isBlank()) {
            throw new IllegalArgumentException("a write needs a point and a value, as texts");
        }
        List<String> line = new ArrayList<>(List.of("write"));
        if (request.get("unit") instanceof Number unit) {
            if (!String.valueOf(unit).matches("[0-9]{1,3}")) {
                throw new IllegalArgumentException("unit: 0 to 255");
            }
            line.add("--unit=" + unit);
        }
        line.addAll(List.of("--", point, value));
        return line;
    }

    private void plan(HttpExchange ex, Map<String, Object> request) throws IOException {
        List<String> line;
        try {
            line = write(request);
        } catch (IllegalArgumentException e) {
            json(ex, 400, Map.of("error", e.getMessage()));
            return;
        }
        if (plans.full()) {
            json(ex, 429, Map.of("error", MAX_PLANS + " changes wait for a confirmation already"));
            return;
        }
        PendingChanges.Asked asked = PendingChanges.plan(runner, line);
        if (asked.question().isEmpty()) {
            json(ex, 200, outcome(asked.outcome()));
            return;
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("plan", plans.hold(line, asked.question().get()));
        m.put("question", asked.question().get());
        json(ex, 200, m);
    }

    private void sendPlan(HttpExchange ex, Map<String, Object> request) throws IOException {
        PendingChanges.Change p = plans.take(request.get("plan")).orElse(null);
        if (p == null) {
            json(ex, 410, Map.of("error", "the plan is unknown, used or expired (after " + PLAN_TTL.toMinutes()
                    + " min): plan the change again. Nothing was sent."));
            return;
        }
        AtomicBoolean changed = new AtomicBoolean();
        CommandRunner.Outcome o = runner.change(p.line(), q -> {
            boolean same = q.equals(p.question());
            changed.set(!same);
            return Optional.of(same);
        });
        if (changed.get()) {
            json(ex, 200, Map.of("code", o.code(), "error", "not sent: the change is not the one that you confirmed "
                    + "(the value before, or the device, changed). Plan it again. Nothing was sent."));
            return;
        }
        trace.accept("ui: write: exit " + o.code());
        json(ex, 200, outcome(o));
    }

    private static Map<String, Object> outcome(CommandRunner.Outcome o) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("code", o.code());
        Object result = null;
        if (!o.out().isBlank()) {
            try {
                result = JsonReader.read(o.out(), LARGE);
            } catch (JsonException e) {
                result = null;
            }
        }
        m.put("result", result);
        String err = o.err().strip();
        m.put("error", err.isEmpty() ? null : err.length() > 8192 ? err.substring(0, 8192) + "…" : err);
        return m;
    }

    private static void json(HttpExchange ex, int status, Object body) throws IOException {
        send(ex, status, "application/json; charset=utf-8", Json.write(body, false).getBytes(StandardCharsets.UTF_8));
    }

    private static void text(HttpExchange ex, int status, String body) throws IOException {
        send(ex, status, "text/plain; charset=utf-8", body.getBytes(StandardCharsets.UTF_8));
    }

    private static void send(HttpExchange ex, int status, String type, byte[] body) throws IOException {
        ex.getResponseHeaders().set("Content-Type", type);
        ex.sendResponseHeaders(status, body.length == 0 ? -1 : body.length);
        if (body.length > 0) {
            try (OutputStream out = ex.getResponseBody()) {
                out.write(body);
            }
        }
    }
}
