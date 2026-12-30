package com.monindo.protocol.modbus.cli.ui;

import com.monindo.protocol.modbus.cli.BuildInfo;
import com.monindo.protocol.modbus.cli.CliException;
import com.monindo.protocol.modbus.cli.Host;
import com.monindo.protocol.modbus.cli.config.SecureFiles;
import com.monindo.protocol.modbus.cli.json.Json;
import com.monindo.protocol.modbus.cli.json.JsonException;
import com.monindo.protocol.modbus.cli.json.JsonReader;
import com.monindo.protocol.modbus.cli.output.Brand;
import com.monindo.protocol.modbus.cli.output.Text;
import com.monindo.protocol.modbus.cli.ui.Operations.Operation;
import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Inet6Address;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * The HTTP server of {@code modbus ui}: the page and its API, on a loopback address only.
 *
 * <p>Each request needs the session cookie, which the address with the token of the start sets. The server refuses a
 * request whose {@code Host} is not its own address (DNS rebinding), and a request that another site starts. The page
 * names an operation of {@link Operations}; {@link Jobs} runs it as a command of the CLI. Thread-safe.
 */
public final class UiServer implements AutoCloseable {

    /** The most octets of the body of a request, except an upload. */
    public static final int MAX_BODY = 256 * 1024;
    /** The name of the session cookie. */
    public static final String COOKIE = "modbus-ui";
    /** The most open streams of events. */
    static final int MAX_STREAMS = 4;
    private static final int THREADS = 16;
    private static final int BATCH = 500;
    /** The events of this time go together: a fast watch makes thousands of them in a second. */
    private static final long GROUP_MILLIS = 50;
    private static final Duration HEARTBEAT = Duration.ofSeconds(3);
    private static final String MARK = "{{nonce}}";
    private static final String THEME = "{{theme}}";
    /** The answer to the last request gets out before the server stops. */
    private static final long LAST_ANSWER_MILLIS = 300;

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Map<String, String> TYPES = Map.of("html", "text/html; charset=utf-8", "js",
            "text/javascript; charset=utf-8", "css", "text/css; charset=utf-8", "svg", "image/svg+xml", "json",
            "application/json; charset=utf-8");
    private static final String FILES = "files.txt";

    private final HttpServer http;
    private final ExecutorService executor;
    private final ScheduledExecutorService reaper;
    private final Consumer<String> trace;
    private final String token;
    private final String self;
    private final Set<String> hosts;
    private final Set<String> origins;
    private final Map<String, byte[]> content = new LinkedHashMap<>();
    private final Semaphore streams = new Semaphore(MAX_STREAMS);
    private final AtomicBoolean closed = new AtomicBoolean();
    private final Desk desk;
    private final Store store;
    private final Jobs jobs;
    private volatile Path opener;
    private volatile Runnable stop = () -> { };
    private volatile long used = System.nanoTime();

    private UiServer(HttpServer http, ExecutorService executor, Host host, Desk desk, Store store,
            Consumer<String> trace) throws IOException {
        this.http = http;
        this.executor = executor;
        this.trace = trace;
        this.desk = desk;
        this.store = store;
        this.jobs = new Jobs(host, desk, store);
        byte[] t = new byte[32];
        RANDOM.nextBytes(t);
        this.token = HexFormat.of().formatHex(t);
        int port = http.getAddress().getPort();
        this.self = http.getAddress().getAddress() instanceof Inet6Address
                ? "[" + http.getAddress().getAddress().getHostAddress() + "]"
                : http.getAddress().getAddress().getHostAddress();
        this.hosts = Set.of(self + ":" + port, "localhost:" + port);
        this.origins = Set.of("http://" + self + ":" + port, "http://localhost:" + port);
        for (String name : new String(resource(FILES), StandardCharsets.UTF_8).lines().toList()) {
            content.put("/" + name, name.contains("/") || !name.matches(".*\\.(html|svg)") ? resource(name)
                    : branded(resource(name)));
        }
        content.put("/brand.js", ("export default Object.freeze(" + Brand.get().json().strip() + ");\n")
                .getBytes(StandardCharsets.UTF_8));
        this.reaper = Executors.newSingleThreadScheduledExecutor(r -> daemon(r, "modbus-ui-reaper"));
        reaper.scheduleWithFixedDelay(jobs::reap, 1, 1, TimeUnit.MINUTES);
    }

    /** Puts the names and the accent of the brand into a page or a picture. */
    private static byte[] branded(byte[] file) {
        Brand b = Brand.get();
        return new String(file, StandardCharsets.UTF_8).replace("{{vendor}}", b.name("vendor"))
                .replace("{{tool}}", b.name("tool")).replace("{{accent}}", b.colour(false, "accent"))
                .getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] resource(String name) throws IOException {
        try (InputStream in = UiServer.class.getResourceAsStream(name)) {
            if (in == null) {
                throw new IOException("the file " + name + " of the page is missing from the jar");
            }
            return in.readAllBytes();
        }
    }

    private static Thread daemon(Runnable r, String name) {
        Thread t = new Thread(r, name);
        t.setDaemon(true);
        return t;
    }

    /**
     * Starts the server.
     *
     * @param listen a loopback address and a TCP port, 0 for a free port
     * @param host the computer
     * @param desk what the page works on
     * @param files the directory where the server keeps the files of the run
     * @param trace the trace lines
     * @return the server, which runs
     * @throws IOException if the port cannot be opened, or a file cannot be written
     * @throws IllegalArgumentException if the address is not a loopback address
     */
    public static UiServer start(InetSocketAddress listen, Host host, Desk desk, Path files, Consumer<String> trace)
            throws IOException {
        if (!listen.getAddress().isLoopbackAddress()) {
            throw new IllegalArgumentException("the page listens on a loopback address only");
        }
        HttpServer http = HttpServer.create(listen, 16);
        ExecutorService executor = Executors.newFixedThreadPool(THREADS, r -> daemon(r, "modbus-ui"));
        Store store = null;
        UiServer server;
        try {
            store = new Store(files);
            server = new UiServer(http, executor, host, desk, store, trace);
        } catch (IOException | RuntimeException e) {
            executor.shutdownNow();
            http.stop(0);
            if (store != null) {
                store.close();
            }
            throw e;
        }
        http.createContext("/", server::handle);
        http.setExecutor(executor);
        http.start();
        return server;
    }

    /**
     * Says how to stop the program: the page can ask for it, and it stops by itself when nobody uses it.
     *
     * @param stop stops the program; it is called from a thread of the server
     * @param idle how long no page is open and no job runs before the stop, or empty for no limit
     */
    public void stopWith(Runnable stop, Optional<Duration> idle) {
        this.stop = stop;
        used = System.nanoTime();
        idle.ifPresent(most -> reaper.scheduleWithFixedDelay(() -> {
            if (streams.availablePermits() < MAX_STREAMS || jobs.active()) {
                used = System.nanoTime();
            } else if (System.nanoTime() - used > most.toNanos()) {
                stop.run();
            }
        }, 200, 200, TimeUnit.MILLISECONDS));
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
     * Writes a private file that leads the browser to the page. Its path holds no secret, so it can be an argument of
     * a process. The server deletes it at the first use.
     *
     * @return the file
     */
    public Path opener() throws IOException {
        Path file = store.root().resolve("open.html");
        SecureFiles.write(file, "<!DOCTYPE html><html lang=\"en\"><head><meta charset=\"utf-8\"><title>"
                + title() + "</title><meta http-equiv=\"refresh\" content=\"0;url=" + url() + "\"></head><body><p>"
                + title() + "</p></body></html>\n");
        opener = file;
        return file;
    }

    /**
     * Stops the server: no new job, each job gets the request to stop and finishes its duty, then the files of the run
     * are deleted.
     */
    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) {
            await();
            return;
        }
        jobs.close();
        reaper.shutdownNow();
        http.stop(0);
        executor.shutdownNow();
        await();
        try {
            store.close();
        } catch (IOException e) {
            trace.accept("ui: the files of the run cannot be deleted: " + SecureFiles.reason(e));
        }
    }

    private void await() {
        try {
            if (!executor.awaitTermination(5, TimeUnit.MINUTES)) {
                trace.accept("ui: a request did not end");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    // ---- requests

    private static String policy(String nonce) {
        return "default-src 'none'; script-src 'self'; style-src 'self'" + (nonce == null ? "" : " 'nonce-" + nonce
                + "'") + "; img-src 'self'; connect-src 'self'; frame-ancestors 'none'; base-uri 'none'; "
                + "form-action 'none'";
    }

    private static String nonce() {
        byte[] b = new byte[18];
        RANDOM.nextBytes(b);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(b);
    }

    private void handle(HttpExchange ex) throws IOException {
        try (ex) {
            Headers h = ex.getResponseHeaders();
            h.set("Content-Security-Policy", policy(null));
            h.set("X-Content-Type-Options", "nosniff");
            h.set("X-Frame-Options", "DENY");
            h.set("Referrer-Policy", "no-referrer");
            h.set("Cache-Control", "no-store");
            h.set("Cross-Origin-Opener-Policy", "same-origin");
            h.set("Cross-Origin-Resource-Policy", "same-origin");
            String host = ex.getRequestHeaders().getFirst("Host");
            if (host == null || !hosts.contains(host)) {
                page(ex, 421, "This server answers only at its own address.");
                return;
            }
            String method = ex.getRequestMethod();
            String path = ex.getRequestURI().getRawPath();
            String query = ex.getRequestURI().getRawQuery();
            if (method.equals("GET") && path.equals("/") && query != null && query.startsWith("token=")) {
                enter(ex, query.substring("token=".length()));
                return;
            }
            if (!authenticated(ex)) {
                noKey(ex);
                return;
            }
            used = System.nanoTime();
            String site = ex.getRequestHeaders().getFirst("Sec-Fetch-Site");
            if (site != null && !site.equals("same-origin") && !site.equals("none")) {
                page(ex, 403, "Requests from other sites are refused.");
                return;
            }
            switch (method) {
                case "GET" -> get(ex, path, query);
                case "POST" -> post(ex, path, query, site);
                default -> {
                    h.set("Allow", "GET, POST");
                    page(ex, 405, "Method not allowed.");
                }
            }
        } catch (RuntimeException e) {
            trace.accept("ui: " + Text.oneLine(String.valueOf(e)));
            internalError(ex);
        }
    }

    private static void noKey(HttpExchange ex) throws IOException {
        page(ex, 401, "Open the address that <code>modbus ui</code> printed in the terminal. It holds the key. A new "
                + "start gives a new key.", "", "This browser has no key for the session");
    }

    /**
     * Sets the cookie, then lets the browser go to the page by itself: after a redirect from a local file, a browser
     * does not send a strict cookie.
     */
    private void enter(HttpExchange ex, String given) throws IOException {
        if (!same(given, token)) {
            noKey(ex);
            return;
        }
        Path file = opener;
        if (file != null) {
            opener = null;
            Files.deleteIfExists(file);
        }
        ex.getResponseHeaders().set("Set-Cookie", COOKIE + "=" + token + "; Path=/; HttpOnly; SameSite=Strict");
        page(ex, 200, "Loading…", "<meta http-equiv=\"refresh\" content=\"0;url=/\">", null);
    }

    private void get(HttpExchange ex, String path, String query) throws IOException {
        if (path.equals("/") && query == null) {
            String nonce = nonce();
            ex.getResponseHeaders().set("Content-Security-Policy", policy(nonce));
            send(ex, 200, TYPES.get("html"), new String(content.get("/index.html"), StandardCharsets.UTF_8)
                    .replace(MARK, nonce).replace(THEME, desk.theme().orElse("")).getBytes(StandardCharsets.UTF_8));
            return;
        }
        byte[] file = content.get(path);
        if (file != null && query == null && !path.equals("/index.html")) {
            send(ex, 200, TYPES.getOrDefault(path.substring(path.lastIndexOf('.') + 1), "text/plain"), file);
            return;
        }
        switch (path) {
            case "/api/info" -> json(ex, 200, info());
            case "/api/operations" -> json(ex, 200, Map.of("operations", Operations.ALL.stream().map(Operation::json)
                    .toList(), "connect", Operations.CONNECT.json()));
            case "/api/events" -> events(ex, query);
            case "/api/sites" -> json(ex, 200, desk.choices());
            default -> {
                if (path.startsWith("/api/files/")) {
                    download(ex, path.substring("/api/files/".length()));
                } else if (path.matches("/api/archives/[0-9]{1,9}")) {
                    archive(ex, Integer.parseInt(path.substring("/api/archives/".length())));
                } else {
                    page(ex, 404, "Not found.");
                }
            }
        }
    }

    private Map<String, Object> info() {
        Map<String, Object> m = new LinkedHashMap<>();
        BuildInfo b = BuildInfo.load();
        m.put("versions", Map.of("modbus-cli", b.cli(), "modbus-common", b.common(), "modbus-client", b.client(),
                "modbus-server", b.server(), "modbus-serial", b.serial()));
        m.put("runtime", BuildInfo.runtime());
        m.putAll(desk.info());
        return m;
    }

    private void post(HttpExchange ex, String path, String query, String site) throws IOException {
        String origin = ex.getRequestHeaders().getFirst("Origin");
        if (origin == null || !origins.contains(origin) || "none".equals(site)) {
            page(ex, 403, "Requests from other sites are refused.");
            return;
        }
        String type = String.valueOf(ex.getRequestHeaders().getFirst("Content-Type"));
        if (path.equals("/api/uploads")) {
            upload(ex, query, type);
            return;
        }
        if (!type.startsWith("application/json")) {
            error(ex, 415, "send JSON");
            return;
        }
        byte[] body = ex.getRequestBody().readNBytes(MAX_BODY + 1);
        if (body.length > MAX_BODY) {
            error(ex, 413, "the request is over " + MAX_BODY + " octets");
            return;
        }
        Map<String, Object> request;
        try {
            request = JsonReader.readObject(new String(body, StandardCharsets.UTF_8));
        } catch (JsonException e) {
            error(ex, 400, "the request is not JSON: " + e.getMessage());
            return;
        }
        try {
            answer(ex, path, request);
        } catch (IllegalArgumentException | CliException e) {
            error(ex, 400, Text.oneLine(e.getMessage()));
        } catch (Jobs.BlockedException e) {
            json(ex, 409, Map.of("error", e.getMessage(), "tasks", e.tasks()));
        } catch (Jobs.StaleException e) {
            json(ex, 409, Map.of("error", e.getMessage(), "stale", true));
        } catch (IllegalStateException e) {
            error(ex, 409, Text.oneLine(e.getMessage()));
        }
    }

    private void answer(HttpExchange ex, String path, Map<String, Object> request) throws IOException {
        switch (path) {
            case "/api/jobs" -> json(ex, 200, jobs.start(operation(request), arguments(request),
                    request.get("typed"), request.get("place")).json());
            case "/api/line" -> json(ex, 200, Map.of("line", jobs.line(operation(request), arguments(request),
                    request.get("place"))));
            case "/api/jobs/cancel" -> {
                job(request).stop();
                json(ex, 200, Map.of("stopping", true));
            }
            case "/api/jobs/answer" -> {
                String wrong = job(request).answer(request.get("question"), Boolean.TRUE.equals(request.get("yes")),
                        request.get("typed"));
                if (wrong != null) {
                    throw new IllegalStateException(wrong);
                }
                json(ex, 200, Map.of("answered", true));
            }
            case "/api/jobs/read" -> {
                job(request).read();
                json(ex, 200, Map.of("read", true));
            }
            case "/api/settings" -> {
                move(request, () -> desk.change(request));
                json(ex, 200, info());
            }
            case "/api/connect" -> {
                Map<String, Object> given = arguments(request);
                move(request, () -> desk.connect(given));
                json(ex, 200, info());
            }
            case "/api/memory" -> {
                desk.keep(request);
                json(ex, 200, Map.of("saved", true));
            }
            case "/api/forget" -> {
                desk.forget();
                json(ex, 200, info());
            }
            case "/api/quit" -> {
                if (jobs.active() && !Boolean.TRUE.equals(request.get("jobs"))) {
                    throw new IllegalStateException("tasks run: say that they can stop too");
                }
                json(ex, 200, Map.of("stopping", true));
                reaper.schedule(() -> stop.run(), LAST_ANSWER_MILLIS, TimeUnit.MILLISECONDS);
            }
            case "/api/refresh" -> {
                desk.refresh();
                json(ex, 200, info());
            }
            default -> error(ex, 404, "not found");
        }
    }

    private void move(Map<String, Object> request, Runnable change) {
        jobs.move(request.get("live"), Boolean.TRUE.equals(request.get("stop")), change);
    }

    private static Operation operation(Map<String, Object> request) {
        return Operations.find(request.get("operation"))
                .orElseThrow(() -> new IllegalArgumentException("unknown operation"));
    }

    private static Map<String, Object> arguments(Map<String, Object> request) {
        Object a = request.get("arguments");
        if (a == null) {
            return Map.of();
        }
        if (a instanceof Map<?, ?> m) {
            Map<String, Object> given = new LinkedHashMap<>();
            m.forEach((k, v) -> given.put(String.valueOf(k), v));
            return given;
        }
        throw new IllegalArgumentException("arguments is an object");
    }

    private Job job(Map<String, Object> request) {
        return jobs.find(request.get("job")).orElseThrow(() -> new IllegalArgumentException("unknown task"));
    }

    private void upload(HttpExchange ex, String query, String type) throws IOException {
        if (!type.startsWith("application/octet-stream") || query == null || !query.startsWith("name=")) {
            error(ex, 415, "send the octets of a file, with its name");
            return;
        }
        byte[] body = ex.getRequestBody().readNBytes(Store.MAX_UPLOAD + 1);
        if (body.length > Store.MAX_UPLOAD) {
            error(ex, 413, "the file is over " + (Store.MAX_UPLOAD >> 20) + " MiB");
            return;
        }
        try {
            json(ex, 200, store.upload(URLDecoder.decode(query.substring("name=".length()), StandardCharsets.UTF_8),
                    body).json());
        } catch (IllegalStateException e) {
            error(ex, 409, e.getMessage());
        } catch (IllegalArgumentException e) {
            error(ex, 400, "the name of the file is not valid");
        }
    }

    /** Sends a file of a job as a download: it is never shown inside the page. */
    private void download(HttpExchange ex, String id) throws IOException {
        Optional<Store.Entry> e = store.find(id);
        if (e.isEmpty()) {
            page(ex, 404, "The file is not there any more.");
            return;
        }
        String name = e.get().name().chars().map(c -> c < 0x20 || c > 0x7e || c == '"' || c == '\\' ? '_' : c)
                .mapToObj(c -> String.valueOf((char) c)).collect(Collectors.joining());
        ex.getResponseHeaders().set("Content-Disposition", "attachment; filename=\"" + name + "\"");
        send(ex, 200, "application/octet-stream", Files.readAllBytes(e.get().path()));
    }

    /** Sends the files of a job as one archive. */
    private void archive(HttpExchange ex, int job) throws IOException {
        List<Store.Entry> files = store.of(job);
        if (files.isEmpty()) {
            page(ex, 404, "The files are not there any more.");
            return;
        }
        ex.getResponseHeaders().set("Content-Disposition", "attachment; filename=\"modbus-task-" + job + ".zip\"");
        ex.getResponseHeaders().set("Content-Type", "application/zip");
        ex.sendResponseHeaders(200, 0);
        try (ZipOutputStream out = new ZipOutputStream(ex.getResponseBody())) {
            for (Store.Entry f : files) {
                out.putNextEntry(new ZipEntry(f.name()));
                Files.copy(f.path(), out);
                out.closeEntry();
            }
        }
    }

    // ---- events

    /** Takes a stream. When none is free, the open ones write first: those of a page that was left end. */
    private boolean freeStream() {
        try {
            for (int i = 0; i < 10; i++) {
                if (streams.tryAcquire(i == 0 ? 0 : 100, TimeUnit.MILLISECONDS)) {
                    return true;
                }
                jobs.wake();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return false;
    }

    private void events(HttpExchange ex, String query) throws IOException {
        long after = 0;
        String header = ex.getRequestHeaders().getFirst("Last-Event-ID");
        String from = header != null ? header : query != null && query.startsWith("after=") ? query.substring(6) : "0";
        if (from.matches("[0-9]{1,18}")) {
            after = Long.parseLong(from);
        }
        if (!freeStream()) {
            error(ex, 429, "the page is open " + MAX_STREAMS + " times already: close one");
            return;
        }
        try {
            ex.getResponseHeaders().set("Content-Type", "text/event-stream; charset=utf-8");
            ex.sendResponseHeaders(200, 0);
            OutputStream out = ex.getResponseBody();
            out.write("retry: 1000\n: modbus ui\n\n".getBytes(StandardCharsets.UTF_8));
            out.flush();
            while (!closed.get()) {
                List<Job.Event> found = jobs.events(after, BATCH, HEARTBEAT);
                StringBuilder sb = new StringBuilder();
                if (found.isEmpty()) {
                    sb.append(": still here\n\n");
                } else {
                    after = found.get(found.size() - 1).sequence();
                    sb.append("id: ").append(after).append("\ndata: [");
                    sb.append(found.stream().map(Job.Event::json).collect(Collectors.joining(","))).append("]\n\n");
                }
                out.write(sb.toString().getBytes(StandardCharsets.UTF_8));
                out.flush();
                if (!found.isEmpty() && found.size() < BATCH) {
                    Thread.sleep(GROUP_MILLIS);
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            streams.release();
        }
    }

    // ---- answers

    private void internalError(HttpExchange ex) {
        try {
            page(ex, 500, "Internal error.");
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

    private static String title() {
        return Brand.get().name("tool") + " · " + Brand.get().name("vendor");
    }

    private static void page(HttpExchange ex, int status, String message) throws IOException {
        page(ex, status, message, "", null);
    }

    /** A small page with the name of the product. It loads nothing. The message is text of this program. */
    private static void page(HttpExchange ex, int status, String message, String head, String heading)
            throws IOException {
        Brand b = Brand.get();
        String nonce = nonce();
        ex.getResponseHeaders().set("Content-Security-Policy", policy(nonce));
        send(ex, status, TYPES.get("html"), ("<!DOCTYPE html>\n<html lang=\"en\"><head><meta charset=\"utf-8\">"
                + "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\"><title>" + title()
                + "</title>" + head + "<style nonce=\"" + nonce + "\">" + b.style() + "</style></head><body><header>"
                + "<span class=\"company\">" + b.name("vendor") + "</span> <span class=\"tool\">" + b.name("tool")
                + "</span></header>" + (heading == null ? "" : "<h1>" + heading + "</h1>") + "<p>" + message + "</p></body></html>\n").getBytes(StandardCharsets.UTF_8));
    }

    private static void error(HttpExchange ex, int status, String message) throws IOException {
        json(ex, status, Map.of("error", message));
    }

    private static void json(HttpExchange ex, int status, Object body) throws IOException {
        send(ex, status, TYPES.get("json"), Json.write(body, false).getBytes(StandardCharsets.UTF_8));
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
