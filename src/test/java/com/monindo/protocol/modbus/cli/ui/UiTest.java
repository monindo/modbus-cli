package com.monindo.protocol.modbus.cli.ui;

import static org.assertj.core.api.Assertions.assertThat;

import com.monindo.protocol.modbus.cli.CliRun;
import com.monindo.protocol.modbus.cli.Host;
import com.monindo.protocol.modbus.cli.Main;
import com.monindo.protocol.modbus.cli.TestSite;
import com.monindo.protocol.modbus.cli.json.Json;
import com.monindo.protocol.modbus.cli.json.JsonReader;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.net.InetAddress;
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
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

/** The server of the page: its guards, the jobs, the changes, the files and the limits. */
@Timeout(120)
class UiTest {

    private static final String MAP = """
            name,unit,address,type,length,order,scale,offset,measure
            setpoint,1,hr:0,int16,,,0.1,,degC
            mode,1,hr:1,uint16,,,,,
            """;

    @TempDir
    Path dir;

    private static int freePort() throws IOException {
        try (ServerSocket s = new ServerSocket(0)) {
            return s.getLocalPort();
        }
    }

    /** One event of a job. */
    private record Event(long seq, int job, String type, Object data) {
        @SuppressWarnings("unchecked")
        Map<String, Object> map() {
            return (Map<String, Object>) data;
        }
    }

    /** A running {@code ui}, with a client that has its cookie. */
    private static final class Ui implements AutoCloseable {
        private final Thread thread;
        final StringWriter out = new StringWriter();
        final StringWriter err = new StringWriter();
        final HttpClient http = HttpClient.newHttpClient();
        final URI url;
        final String base;
        final String cookie;

        Ui(Host host, String... args) throws Exception {
            thread = Thread.ofPlatform().start(() -> Main.run(args, new PrintWriter(out, true),
                    new PrintWriter(err, true), false, host));
            long end = System.nanoTime() + Duration.ofSeconds(20).toNanos();
            while (!err.toString().contains("Stop with Ctrl+C") && thread.isAlive() && System.nanoTime() < end) {
                Thread.sleep(10);
            }
            assertThat(err.toString()).contains("Stop with Ctrl+C");
            url = URI.create(out.toString().strip());
            base = "http://" + url.getAuthority();
            HttpResponse<String> login = get(url.getPath() + "?" + url.getQuery(), null);
            assertThat(login.statusCode()).isEqualTo(200);
            assertThat(login.body()).contains("url=/", "Monindo").doesNotContain(url.getQuery());
            cookie = login.headers().firstValue("Set-Cookie").orElseThrow();
            assertThat(cookie).contains("HttpOnly", "SameSite=Strict");
        }

        String key() {
            return cookie.split(";")[0];
        }

        HttpResponse<String> get(String path, String withCookie, String... headers) throws Exception {
            HttpRequest.Builder r = HttpRequest.newBuilder(URI.create(base + path));
            if (withCookie != null) {
                r.header("Cookie", withCookie);
            }
            if (headers.length > 0) {
                r.headers(headers);
            }
            return http.send(r.build(), HttpResponse.BodyHandlers.ofString());
        }

        HttpResponse<String> send(String path, String type, byte[] body, String... headers) throws Exception {
            HttpRequest.Builder r = HttpRequest.newBuilder(URI.create(base + path)).header("Cookie", key())
                    .header("Content-Type", type).POST(HttpRequest.BodyPublishers.ofByteArray(body));
            if (headers.length > 0) {
                r.headers(headers);
            }
            return http.send(r.build(), HttpResponse.BodyHandlers.ofString());
        }

        HttpResponse<String> post(String path, Map<String, Object> body) throws Exception {
            return send(path, "application/json", Json.write(body, false).getBytes(StandardCharsets.UTF_8), "Origin",
                    base);
        }

        Map<String, Object> ok(String path, Map<String, Object> body) throws Exception {
            HttpResponse<String> r = post(path, body);
            assertThat(r.statusCode()).as(r.body()).isEqualTo(200);
            return JsonReader.readObject(r.body());
        }

        String upload(String name, String text) throws Exception {
            HttpResponse<String> r = send("/api/uploads?name=" + name, "application/octet-stream",
                    text.getBytes(StandardCharsets.UTF_8), "Origin", base);
            assertThat(r.statusCode()).as(r.body()).isEqualTo(200);
            return String.valueOf(JsonReader.readObject(r.body()).get("id"));
        }

        int start(String operation, Map<String, Object> args) throws Exception {
            return start(operation, args, null);
        }

        int start(String operation, Map<String, Object> args, String typed) throws Exception {
            return ((Number) ok("/api/jobs", body(operation, args, typed)).get("job")).intValue();
        }

        HttpResponse<String> refused(String operation, Map<String, Object> args, String typed) throws Exception {
            return post("/api/jobs", body(operation, args, typed));
        }

        private Map<String, Object> body(String operation, Map<String, Object> args, String typed)
                throws Exception {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("operation", operation);
            m.put("arguments", args);
            m.put("typed", typed);
            m.put("place", info().get("place"));
            return m;
        }

        Map<String, Object> info() throws Exception {
            return JsonReader.readObject(get("/api/info", key()).body());
        }

        /** Reads the events of a job from the start, until one fits. */
        List<Event> until(int job, Predicate<Event> last) throws Exception {
            HttpResponse<InputStream> r = http.send(HttpRequest.newBuilder(URI.create(base + "/api/events?after=0"))
                    .header("Cookie", key()).build(), HttpResponse.BodyHandlers.ofInputStream());
            assertThat(r.statusCode()).isEqualTo(200);
            List<Event> found = new ArrayList<>();
            try (BufferedReader in = new BufferedReader(new InputStreamReader(r.body(), StandardCharsets.UTF_8))) {
                for (String line = in.readLine(); line != null; line = in.readLine()) {
                    if (line.startsWith("data: ")) {
                        List<?> batch = (List<?>) JsonReader.read(line.substring(6), new JsonReader.Limits(64 << 20,
                                64, 1_000_000, 1 << 20));
                        for (Object o : batch) {
                            Map<?, ?> m = (Map<?, ?>) o;
                            Event e = new Event(((Number) m.get("seq")).longValue(),
                                    ((Number) m.get("job")).intValue(), String.valueOf(m.get("type")), m.get("data"));
                            if (e.job() == job) {
                                found.add(e);
                                if (last.test(e)) {
                                    return found;
                                }
                                assertThat(e.type().equals("state") && "failed".equals(e.map().get("state")))
                                        .as("" + found).isFalse();
                            }
                        }
                    }
                }
            }
            throw new AssertionError("the stream ended: " + found);
        }

        List<Event> end(int job) throws Exception {
            return until(job, e -> e.type().equals("state") && List.of("done", "failed").contains(e.map()
                    .get("state")));
        }

        Map<String, Object> question(int job) throws Exception {
            List<Event> all = until(job, e -> e.type().equals("question"));
            return all.get(all.size() - 1).map();
        }

        HttpResponse<String> answer(int job, Object question, boolean yes, String typed) throws Exception {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("job", job);
            m.put("question", question);
            m.put("yes", yes);
            m.put("typed", typed);
            return post("/api/jobs/answer", m);
        }

        void cancel(int job) throws Exception {
            ok("/api/jobs/cancel", Map.of("job", job));
        }

        @Override
        public void close() throws Exception {
            http.shutdownNow();
            thread.interrupt();
            thread.join(Duration.ofSeconds(30));
            assertThat(thread.isAlive()).isFalse();
        }
    }

    private static int code(List<Event> events) {
        return ((Number) events.get(events.size() - 1).map().get("code")).intValue();
    }

    private static Object last(List<Event> events, String type) {
        return events.stream().filter(e -> e.type().equals(type)).map(Event::data).reduce((a, b) -> b).orElse(null);
    }

    private static String text(Object o) {
        return Json.write(o, false);
    }

    private TestSite site() throws IOException {
        TestSite site = TestSite.start(dir);
        site.clock = java.time.Clock.systemUTC();
        assertThat(site.run("site", "add", "plant", "--tcp", site.address(), "--unit", "1").code()).isZero();
        site.file("map.csv", MAP);
        assertThat(site.run("--site", "plant", "map", "import", "map.csv").code()).isZero();
        return site;
    }

    private static String value(TestSite site, String point) {
        CliRun r = site.run("--site", "plant", "read", point);
        assertThat(r.code()).isZero();
        return r.out().replaceAll("(?s).*\"value\": ([^,]+),.*", "$1");
    }

    // ---- guards

    @Test
    void theServerRefusesWhatIsNotFromItsPage() throws Exception {
        try (TestSite site = site(); Ui ui = new Ui(site.host(), "--site", "plant", "ui")) {
            for (String wrong : Arrays.asList(null, "modbus-ui=00", "other=" + ui.key())) {
                HttpResponse<String> r = ui.get("/", wrong);
                assertThat(r.statusCode()).isEqualTo(401);
                assertThat(r.body()).contains("Monindo", "modbus").doesNotContain("<script", "src=", "<link");
            }
            assertThat(ui.get("/?token=00", null).statusCode()).isEqualTo(401);
            assertThat(ui.get("/api/info", null).statusCode()).isEqualTo(401);

            HttpResponse<String> one = ui.get("/", ui.key());
            HttpResponse<String> two = ui.get("/", ui.key());
            String policy = one.headers().firstValue("Content-Security-Policy").orElseThrow();
            assertThat(policy).matches("default-src 'none'; script-src 'self'; style-src 'self' 'nonce-[\\w-]{24}'; "
                    + "img-src 'self'; connect-src 'self'; frame-ancestors 'none'; base-uri 'none'; "
                    + "form-action 'none'");
            String nonce = policy.replaceAll(".*'nonce-([\\w-]+)'.*", "$1");
            assertThat(one.body()).contains("content=\"" + nonce + "\"", "Monindo").doesNotContain("{{");
            assertThat(two.body()).doesNotContain(nonce);
            assertThat(one.headers().firstValue("Cache-Control")).contains("no-store");
            assertThat(one.headers().firstValue("X-Frame-Options")).contains("DENY");
            for (String file : List.of("/app.js", "/app.css", "/brand.js", "/icon.svg", "/views/map.js",
                    "/vendor/vuetify.min.js")) {
                HttpResponse<String> r = ui.get(file, ui.key());
                assertThat(r.statusCode()).as(file).isEqualTo(200);
                assertThat(r.headers().firstValue("Content-Security-Policy").orElseThrow()).doesNotContain("nonce");
            }
            for (String file : List.of("/index.html", "/brand.json", "/files.txt", "/coverage.json", "/../app.js",
                    "/views/", "/api/files/00", "/api/nothing", "/app.js?x")) {
                assertThat(ui.get(file, ui.key()).statusCode()).as(file).isEqualTo(404);
            }

            for (String fetch : List.of("cross-site", "same-site")) {
                assertThat(ui.get("/api/info", ui.key(), "Sec-Fetch-Site", fetch).statusCode()).isEqualTo(403);
            }
            assertThat(ui.get("/api/info", ui.key(), "Sec-Fetch-Site", "same-origin").statusCode()).isEqualTo(200);
            byte[] empty = "{}".getBytes(StandardCharsets.UTF_8);
            assertThat(ui.send("/api/jobs", "application/json", empty).statusCode()).isEqualTo(403);
            assertThat(ui.send("/api/jobs", "application/json", empty, "Origin", "http://evil.example").statusCode())
                    .isEqualTo(403);
            assertThat(ui.send("/api/jobs", "application/json", empty, "Origin", ui.base, "Sec-Fetch-Site", "none")
                    .statusCode()).isEqualTo(403);
            assertThat(ui.send("/api/jobs", "text/plain", empty, "Origin", ui.base).statusCode()).isEqualTo(415);
            assertThat(ui.send("/api/jobs", "application/json", "no".getBytes(StandardCharsets.UTF_8), "Origin",
                    ui.base).statusCode()).isEqualTo(400);
            assertThat(ui.send("/api/jobs", "application/json", new byte[UiServer.MAX_BODY + 1], "Origin", ui.base)
                    .statusCode()).isEqualTo(413);
            assertThat(ui.post("/api/other", Map.of()).statusCode()).isEqualTo(404);
            assertThat(foreignHost(ui)).contains("421");
            HttpRequest put = HttpRequest.newBuilder(URI.create(ui.base + "/")).header("Cookie", ui.key())
                    .PUT(HttpRequest.BodyPublishers.noBody()).build();
            assertThat(ui.http.send(put, HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(405);
        }
    }

    /** The status line of a request with another Host, as after DNS rebinding. */
    private static String foreignHost(Ui ui) throws IOException {
        try (Socket s = new Socket(InetAddress.getLoopbackAddress(), ui.url.getPort())) {
            s.getOutputStream().write(("GET / HTTP/1.1\r\nHost: evil.example\r\nCookie: " + ui.key()
                    + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
            return new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.US_ASCII))
                    .readLine();
        }
    }

    @Test
    void theOptionsOfTheStartAreChecked() throws Exception {
        try (TestSite site = site()) {
            assertThat(site.run("--site", "plant", "ui", "--listen", "192.0.2.1:8080").code()).isEqualTo(2);
            assertThat(site.run("--site", "plant", "ui", "--yes").code()).isEqualTo(2);
            assertThat(site.run("--site", "plant", "ui", "--serve-config", "missing.yaml").code()).isEqualTo(2);
            String[] many = Stream.concat(Stream.of("--site", "plant", "ui"), Stream.generate(
                    () -> "--serve-config=map.csv").limit(17)).toArray(String[]::new);
            assertThat(site.run(many).err()).contains("at most 16");
            assertThat(site.run("ui", "--idle", "1s").code()).isEqualTo(2);
            assertThat(site.run("ui", "--duration", "1s").code()).isZero();
            assertThat(site.run("--site", "none", "ui").code()).isEqualTo(2);
            assertThat(site.run("--site", "plant", "ui", "--duration", "1s").code()).isZero();
        }
    }

    @Test
    void theBrowserGetsAPrivateFileAndNoKey() throws Exception {
        AtomicReference<Path> given = new AtomicReference<>();
        AtomicReference<String> content = new AtomicReference<>();
        try (TestSite site = site()) {
            Host host = site.host().withBrowser(file -> {
                given.set(file);
                try {
                    content.set(Files.readString(file));
                } catch (IOException e) {
                    throw new IllegalStateException(e);
                }
                return true;
            });
            try (Ui ui = new Ui(host, "--site", "plant", "ui", "--open")) {
                long end = System.nanoTime() + Duration.ofSeconds(10).toNanos();
                while (content.get() == null && System.nanoTime() < end) {
                    Thread.sleep(10);
                }
                assertThat(content.get()).contains(ui.url.getQuery());
                assertThat(given.get().toString()).doesNotContain(ui.url.getQuery());
                assertThat(ui.err.toString()).doesNotContain("cannot be started");
            }
            assertThat(given.get()).doesNotExist();
            try (Ui ui = new Ui(site.host().withBrowser(f -> false), "--site", "plant", "ui", "--open")) {
                long end = System.nanoTime() + Duration.ofSeconds(10).toNanos();
                while (!ui.err.toString().contains("open the address yourself") && System.nanoTime() < end) {
                    Thread.sleep(10);
                }
                assertThat(ui.err.toString()).contains("open the address yourself");
            }
        }
        try (Stream<Path> left = Files.list(dir.resolve("state"))) {
            assertThat(left.map(p -> p.getFileName().toString())).noneMatch(n -> n.startsWith("ui-"));
        }
    }

    // ---- the choice of the device

    @Test
    void thePageConnectsToATypedDevice() throws Exception {
        try (TestSite site = site()) {
            try (Ui ui = new Ui(site.host(), "ui")) {
                assertThat(ui.get("/api/info", ui.key()).body()).contains("\"connected\":false", "\"start\":false",
                        "\"sites\":[\"plant\"]", "\"recent\":[]");
                assertThat(ui.refused("ping", Map.of(), null).body()).contains("connect to a device first");
                assertThat(ui.post("/api/line", Map.of("operation", "ping")).body()).contains("connect to a device");
                assertThat(code(ui.end(ui.start("site list", Map.of())))).isZero();
                for (Map<String, Object> wrong : List.<Map<String, Object>>of(Map.of(), Map.of("unit", 1),
                        Map.of("tcp", "127.0.0.1:99999"), Map.of("tcp", "127.0.0.1", "serial", "x"), Map.of("file", "x"),
                        Map.of("tcp", "127.0.0.1", "unit", 300), Map.of("tls", "127.0.0.1", "certificates", "/etc"))) {
                    assertThat(ui.post("/api/connect", Map.of("arguments", wrong)).statusCode()).as("" + wrong)
                            .isEqualTo(400);
                }
                assertThat(ui.get("/api/info", ui.key()).body()).contains("\"connected\":false");
                Map<String, Object> typed = Map.of("tcp", site.address(), "unit", 1, "timeout", "2s");
                Map<String, Object> info = ui.ok("/api/connect", Map.of("arguments", typed));
                assertThat(text(info)).contains("\"connected\":true", "\"timeout\":\"2s\"", "\"unit\":1",
                        "\"readOnly\":null");
                assertThat(text(last(ui.end(ui.start("read", Map.of("points", List.of("hr:0")))), "result")))
                        .contains("[200]");
                // The name to type is the address, as for a target of the start.
                assertThat(info.get("name")).isEqualTo("tcp:" + site.address());

                assertThat(text(ui.ok("/api/connect", Map.of("arguments", Map.of("tcp", site.address(), "unit", 1,
                        "readOnly", true))))).contains("you chose read-only");
                assertThat(code(ui.end(ui.start("write", Map.of("point", "hr:0", "values", List.of("1"))))))
                        .isEqualTo(5);
                assertThat(text(ui.ok("/api/settings", Map.of("site", "plant")))).contains("\"profile\":\"plant\"",
                        "\"typed\":null", "\"readOnly\":null");
                Map<String, Object> none = new LinkedHashMap<>();
                none.put("site", null);
                assertThat(text(ui.ok("/api/settings", none))).contains("\"connected\":false");
                ui.ok("/api/memory", Map.of("theme", "dark"));
                assertThat(ui.post("/api/memory", Map.of("theme", "\"><b>")).statusCode()).isEqualTo(400);
            }
            assertThat(site.writes).isEmpty();
            // The next start knows the devices and the theme, and connects to none.
            try (Ui ui = new Ui(site.host(), "ui")) {
                String info = ui.get("/api/info", ui.key()).body();
                assertThat(info).contains("\"connected\":false");
                assertThat((List<?>) JsonReader.readObject(info).get("recent")).hasSize(3);
                assertThat(ui.get("/", ui.key()).body()).contains("name=\"theme\" content=\"dark\"");
                assertThat(text(ui.ok("/api/forget", Map.of()))).contains("\"recent\":[]");
                assertThat(ui.get("/", ui.key()).body()).contains("content=\"dark\"");
            }
            site.file("state/ui.json", "{\"theme\": \"\\\"><script>\", \"recent\": [1, {\"name\": 2}]}");
            try (Ui ui = new Ui(site.host(), "--read-only", "ui")) {
                assertThat(ui.get("/", ui.key()).body()).contains("name=\"theme\" content=\"\"");
                // The lock of the start stays for each device.
                assertThat(text(ui.ok("/api/connect", Map.of("arguments", Map.of("tcp", site.address(), "unit", 1)))))
                        .contains("--read-only is given");
            }
        }
    }

    @Test
    void aDefaultSiteThatCannotBeUsedDoesNotStopTheStart() throws Exception {
        try (TestSite site = site()) {
            assertThat(site.run("site", "use", "plant").code()).isZero();
            try (Ui ui = new Ui(site.host(), "ui")) {
                assertThat(ui.get("/api/info", ui.key()).body()).contains("\"profile\":\"plant\"", "\"start\":true");
            }
            site.file("config/sites/plant.yaml", "nonsense: true\n");
            try (Ui ui = new Ui(site.host(), "ui")) {
                assertThat(ui.get("/api/info", ui.key()).body()).contains("\"connected\":false", "nonsense");
            }
        }
    }

    @Test
    void thePageStopsTheProgram() throws Exception {
        try (TestSite site = site()) {
            Ui ui = new Ui(site.host(), "ui");
            ui.ok("/api/connect", Map.of("arguments", Map.of("tcp", site.address(), "unit", 1)));
            int job = ui.start("watch", Map.of("points", List.of("hr:0")));
            ui.until(job, e -> e.type().equals("line"));
            assertThat(ui.post("/api/quit", Map.of()).statusCode()).isEqualTo(409);
            ui.ok("/api/quit", Map.of("jobs", true));
            assertThat(ui.thread.join(Duration.ofSeconds(20))).isTrue();
            ui.close();
        }
    }

    @Test
    void theServerStopsWhenNobodyUsesItAndNoJobRuns() throws Exception {
        try (TestSite site = site()) {
            Host host = site.host();
            Desk desk = new Desk(host, new Desk.Start(List.of("--site=plant"), java.util.Optional.empty(), List.of(),
                    Map.of(), false, java.util.Optional.empty(), List.of()), false, false);
            java.util.concurrent.CountDownLatch stopped = new java.util.concurrent.CountDownLatch(1);
            try (UiServer server = UiServer.start(new java.net.InetSocketAddress(InetAddress.getLoopbackAddress(), 0),
                    host, desk, dir.resolve("state"), t -> { }); HttpClient http = HttpClient.newHttpClient()) {
                URI url = server.url();
                String base = "http://" + url.getAuthority();
                String key = http.send(HttpRequest.newBuilder(url).build(), HttpResponse.BodyHandlers.discarding())
                        .headers().firstValue("Set-Cookie").orElseThrow().split(";")[0];
                HttpResponse<String> job = http.send(HttpRequest.newBuilder(URI.create(base + "/api/jobs"))
                        .header("Cookie", key).header("Origin", base).header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString("{\"operation\":\"watch\",\"arguments\":"
                                + "{\"points\":[\"setpoint\"],\"duration\":\"2s\"},\"place\":1}")).build(),
                        HttpResponse.BodyHandlers.ofString());
                assertThat(job.statusCode()).as(job.body()).isEqualTo(200);
                server.stopWith(stopped::countDown, java.util.Optional.of(Duration.ofMillis(500)));
                assertThat(stopped.await(1200, java.util.concurrent.TimeUnit.MILLISECONDS)).isFalse();
                assertThat(stopped.await(20, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            }
        }
    }

    // ---- the change of site

    /** Two sites with a device each; the second one holds other values. */
    private TestSite twoSites(TestSite other) throws Exception {
        TestSite site = site();
        assertThat(site.run("site", "add", "north", "--tcp", other.address(), "--unit", "1", "--timeout", "3s",
                "--description", "The <b>north</b> plant").code()).isZero();
        return site;
    }

    private static Map<String, Object> with(String key, Object value, Object... more) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put(key, value);
        for (int i = 0; i < more.length; i += 2) {
            m.put(String.valueOf(more[i]), more[i + 1]);
        }
        return m;
    }

    @Test
    void aStartWithoutASiteAsksAndSendsNothing() throws Exception {
        try (TestSite site = site(); Ui ui = new Ui(site.host(), "ui")) {
            site.file("config/sites/broken.yaml", "nonsense: [\n");
            Map<String, Object> choices = JsonReader.readObject(ui.get("/api/sites", ui.key()).body());
            assertThat(text(choices)).contains("\"name\":\"plant\"", "\"name\":\"broken\"", "\"problem\":\"");
            assertThat(ui.info()).containsEntry("connected", false).containsEntry("site", null);
            assertThat(site.clients()).isZero();
            assertThat(code(ui.end(ui.start("site use", Map.of("site", "plant"))))).isZero();
            assertThat(ui.get("/api/sites", ui.key()).body()).contains("\"default\":\"plant\"");
            assertThat(code(ui.end(ui.start("site use", Map.of("none", true))))).isZero();
            assertThat(ui.get("/api/sites", ui.key()).body()).contains("\"default\":null");
            assertThat(site.clients()).isZero();
        }
    }

    @Test
    void anotherPageCannotSendToTheNewSite() throws Exception {
        try (TestSite other = TestSite.start(dir.resolve("other")); TestSite site = twoSites(other);
                Ui ui = new Ui(site.host(), "--site", "plant", "ui")) {
            Object old = ui.info().get("place");
            Map<String, Object> write = with("operation", "write", "arguments", Map.of("point", "hr:0", "values",
                    List.of("7")), "place", old);
            assertThat(ui.ok("/api/settings", Map.of("site", "north"))).containsEntry("site", "north");
            // The second page still shows the first site, and sends its number.
            HttpResponse<String> late = ui.post("/api/jobs", write);
            assertThat(late.statusCode()).isEqualTo(409);
            assertThat(late.body()).contains("\"stale\":true", "another page changed");
            assertThat(ui.post("/api/line", write).statusCode()).isEqualTo(409);
            write.remove("place");
            assertThat(ui.post("/api/jobs", write).statusCode()).isEqualTo(409);
            assertThat(site.writes).isEmpty();
            assertThat(other.writes).isEmpty();
            // A change of a setting gives a new number too, and the stream tells it to each page.
            Object now = ui.info().get("place");
            assertThat(ui.ok("/api/settings", Map.of("unit", "2")).get("place")).isNotEqualTo(now);
            assertThat(ui.until(0, e -> e.type().equals("place"))).isNotEmpty();
        }
    }

    @Test
    void aChangeOfSiteWaitsForTheValuesToGoBack() throws Exception {
        try (TestSite other = TestSite.start(dir.resolve("other")); TestSite site = twoSites(other);
                Ui ui = new Ui(site.host(), "--site", "plant", "--timeout", "4s", "ui")) {
            assertThat(text(ui.info().get("origins"))).contains("\"timeout\":\"start\"", "\"unit\":\"profile\"");
            String plan = ui.upload("plan.yaml", """
                    points:
                      - {name: One, command: {point: mode, value: 3}, expect: {point: mode, value: 9}, settle: 60s}
                    """);
            int job = ui.start("checkout", Map.of("plan", plan));
            ui.answer(job, ui.question(job).get("id"), true, null);
            long end = System.nanoTime() + Duration.ofSeconds(10).toNanos();
            while (site.writes.isEmpty() && System.nanoTime() < end) {
                Thread.sleep(20);
            }
            HttpResponse<String> refused = ui.post("/api/settings", Map.of("site", "north"));
            assertThat(refused.statusCode()).isEqualTo(409);
            assertThat(refused.body()).contains("\"tasks\":[", "\"operation\":\"checkout\"", "\"site\":\"plant\"");
            assertThat(ui.info()).containsEntry("site", "plant");

            Map<String, Object> info = ui.ok("/api/settings", Map.of("site", "north", "stop", true));
            assertThat(info).containsEntry("site", "north").containsEntry("description", "The <b>north</b> plant");
            // The value is back before the site is another one, and the options of the start do not come along.
            assertThat(value(site, "mode")).isEqualTo("1");
            assertThat(other.writes).isEmpty();
            assertThat(text(info)).contains("\"timeout\":\"3s\"");
            assertThat(text(info.get("origins"))).contains("\"timeout\":\"profile\"");
            assertThat(ui.post("/api/settings", Map.of("site", "none")).statusCode()).isEqualTo(400);
            assertThat(ui.info()).containsEntry("site", "north");
            int write = ui.start("write", Map.of("point", "hr:0", "values", List.of("7")));
            ui.answer(write, ui.question(write).get("id"), true, null);
            ui.end(write);
            List<String> trail = Files.readAllLines(dir.resolve("state/audit.jsonl"));
            assertThat(trail.get(trail.size() - 1)).contains("\"site\":\"north\"");
            assertThat(ui.ok("/api/settings", Map.of("start", true))).containsEntry("site", "plant");
        }
    }

    @Test
    void aChangeOfSiteCancelsAPlanAndLeavesASimulation() throws Exception {
        try (TestSite other = TestSite.start(dir.resolve("other")); TestSite site = twoSites(other);
                Ui ui = new Ui(site.host(), "--site", "plant", "--read-only", "ui")) {
            int sim = ui.start("sim", Map.of("listen", "127.0.0.1:" + freePort()));
            ui.until(sim, e -> e.type().equals("progress") && "listening".equals(e.map().get("kind")));
            assertThat(text(ui.ok("/api/settings", Map.of("site", "north")))).contains("--read-only is given");
            assertThat(String.valueOf(ui.until(sim, e -> e.type().equals("state")))).contains("running");
            ui.cancel(sim);
            ui.end(sim);
        }
        try (TestSite other = TestSite.start(dir.resolve("other2")); TestSite site = TestSite.start(dir)) {
            site.clock = java.time.Clock.systemUTC();
            site.run("site", "add", "far", "--tcp", other.address(), "--unit", "1");
            site.file("config/sites/locked.yaml", "target: {tcp: \"" + site.address() + "\"}\nunit: 1\nread-only: true\n");
            try (Ui ui = new Ui(site.host(), "--site", "far", "ui")) {
                int job = ui.start("write", Map.of("point", "hr:0", "values", List.of("7")));
                ui.question(job);
                assertThat(text(ui.ok("/api/settings", Map.of("site", "locked")))).contains("is read-only");
                assertThat(code(ui.end(job))).isEqualTo(5);
                assertThat(other.writes).isEmpty();
                assertThat(code(ui.end(ui.start("write", Map.of("point", "hr:0", "values", List.of("7")))))).isEqualTo(5);
                assertThat(site.writes).isEmpty();
            }
        }
    }

    @Test
    void aValueThatIsNotBackStaysUntilThePersonReadsIt() throws Exception {
        TestSite site = site();
        try (site; Ui ui = new Ui(site.host(), "--site", "plant", "--timeout", "1s", "--retries", "0", "ui")) {
            int write = ui.start("write", Map.of("point", "mode", "values", List.of("2")));
            ui.answer(write, ui.question(write).get("id"), true, null);
            assertThat(code(ui.end(write))).isZero();
            String plan = ui.upload("plan.yaml", """
                    points:
                      - {name: One, command: {point: mode, value: 3}, expect: {point: mode, value: 9}, settle: 2s}
                    """);
            int checkout = ui.start("checkout", Map.of("plan", plan));
            ui.answer(checkout, ui.question(checkout).get("id"), true, null);
            long end = System.nanoTime() + Duration.ofSeconds(10).toNanos();
            while (site.writes.size() < 2 && System.nanoTime() < end) {
                Thread.sleep(20);
            }
            site.close();
            Map<?, ?> last = ui.end(checkout).getLast().map();
            assertThat(last.get("attention")).isEqualTo(true);
            assertThat(text(last.get("notBack"))).contains("\"target\":\"hr:1 of unit 1\"", "\"before\":[2]", "reason");
            ui.ok("/api/jobs/read", Map.of("job", checkout));
            assertThat(ui.until(checkout, e -> e.type().equals("read"))).isNotEmpty();
        }
    }

    @Test
    void anUndoThatFailsNamesTheValuesThatAreNotBack() throws Exception {
        try (TestSite site = site(); Ui ui = new Ui(site.host(), "--site", "plant", "ui")) {
            int write = ui.start("write", Map.of("point", "mode", "values", List.of("2")));
            ui.answer(write, ui.question(write).get("id"), true, null);
            assertThat(code(ui.end(write))).isZero();
            int undo = ui.start("undo", Map.of());
            Object question = ui.question(undo).get("id");
            // From now, the device refuses each write.
            site.absent.addAll(List.of(6, 16));
            ui.answer(undo, question, true, null);
            Map<?, ?> last = ui.end(undo).getLast().map();
            assertThat(last.get("attention")).isEqualTo(true);
            assertThat(text(last.get("notBack"))).contains("\"before\":[1]");
        }
    }

    @Test
    void theSettingsOfTheSessionGoBackToTheProfile() throws Exception {
        try (TestSite site = site(); Ui ui = new Ui(site.host(), "--site", "plant", "ui")) {
            assertThat(text(ui.ok("/api/settings", Map.of("timeout", "7s")).get("origins")))
                    .contains("\"timeout\":\"session\"", "\"retries\":\"default\"");
            assertThat(code(ui.end(ui.start("site set", Map.of("site", "plant", "timeout", "7s", "devices",
                    List.of("1=boiler")))))).isZero();
            ui.ok("/api/refresh", Map.of());
            Map<String, Object> info = ui.ok("/api/settings", Map.of("profile", true));
            assertThat(text(info)).contains("\"timeout\":\"profile\"", "\"timeout\":\"7s\"", "{\"1\":\"boiler\"}");
        }
    }

    // ---- the memory

    @Test
    void theMemoryStaysAndHoldsNoSecret() throws Exception {
        Path memory = dir.resolve("state/ui.json");
        try (TestSite site = site()) {
            try (Ui ui = new Ui(site.host(), "ui")) {
                ui.ok("/api/settings", Map.of("site", "plant"));
                ui.ok("/api/memory", Map.of("help", true, "live", "5s", "theme", "dark", "place",
                        "device/points/setpoint"));
                for (Map<String, Object> wrong : List.<Map<String, Object>>of(Map.of("live", "3s"),
                        Map.of("theme", "x"), Map.of("place", "../x"), Map.of("place", "device/points/a\nb"))) {
                    assertThat(ui.post("/api/memory", wrong).statusCode()).as("" + wrong).isEqualTo(400);
                }
                ui.end(ui.start("read", Map.of("points", List.of("setpoint"))));
            }
            String text = Files.readString(memory);
            assertThat(text).contains("\"schema\": \"modbus-ui-memory/1\"", "\"lastSite\": \"plant\"")
                    .doesNotContain("200", "token");
            if (Files.getFileStore(memory).supportsFileAttributeView("posix")) {
                assertThat(java.nio.file.attribute.PosixFilePermissions.toString(
                        Files.getPosixFilePermissions(memory))).isEqualTo("rw-------");
            }
            try (Ui ui = new Ui(site.host(), "ui")) {
                assertThat(ui.info()).containsEntry("connected", false);
                assertThat(text(ui.info().get("memory"))).contains("\"help\":true", "\"live\":\"5s\"");
                assertThat(text(ui.ok("/api/settings", Map.of("site", "plant")).get("memory")))
                        .contains("\"place\":\"device/points/setpoint\"");
            }
        }
    }

    @Test
    void aMemoryThatIsNotValidCountsAsEmpty() throws Exception {
        Path file = Files.createDirectories(dir.resolve("m")).resolve("ui.json");
        for (String wrong : List.of("{", "[]", "{\"schema\":\"other/1\",\"theme\":\"dark\"}", "x".repeat((1 << 20) + 1))) {
            Files.writeString(file, wrong);
            Memory memory = new Memory(file.getParent());
            assertThat(memory.problem()).isPresent();
            assertThat(memory.problem()).isEmpty();
            assertThat(memory.theme()).isEmpty();
            assertThat(memory.recent()).isEmpty();
        }
        // The form before the schema, with a key that somebody added.
        Files.writeString(file, "{\"theme\":\"dark\",\"password\":\"p1\",\"recent\":[{\"name\":\"a\",\"arguments\":"
                + "{\"tcp\":\"192.0.2.1\",\"password\":\"p2\"}},{\"name\":\"b\",\"site\":\"../x\"}]}");
        Memory memory = new Memory(file.getParent());
        assertThat(memory.problem()).isEmpty();
        assertThat(memory.theme()).contains("dark");
        assertThat(memory.recent()).hasSize(1);
        for (int i = 0; i < 12; i++) {
            memory.add(Map.of("name", "s" + i, "site", "s" + i), java.time.Instant.EPOCH);
        }
        assertThat(memory.recent()).hasSize(Memory.MAX_RECENT);
        assertThat(Files.readString(file)).doesNotContain("password", "p1", "p2");
        memory.forget();
        assertThat(memory.recent()).isEmpty();
        assertThat(memory.theme()).contains("dark");
    }

    // ---- jobs

    @Test
    void readsGiveTheirResultAndTheEventsComeAgain() throws Exception {
        try (TestSite site = site(); Ui ui = new Ui(site.host(), "--site", "plant", "ui")) {
            int read = ui.start("read", Map.of("points", List.of("setpoint")));
            List<Event> events = ui.end(read);
            assertThat(code(events)).isZero();
            assertThat(text(last(events, "result"))).contains("modbus-cli/read/1", "\"value\":20");
            assertThat(events).extracting(Event::seq).isSorted();
            assertThat(ui.end(read)).isEqualTo(events);

            List<Event> dump = ui.end(ui.start("dump", Map.of("table", "hr", "count", 6, "interpret", true)));
            assertThat(text(last(dump, "result"))).contains("modbus-cli/dump/2", "interpreted", "errors");
            assertThat(String.valueOf(ui.end(ui.start("read", Map.of("points", List.of("nope"))))))
                    .contains("not a point").doesNotContain("/ui-");
            List<Event> map = ui.end(ui.start("map export", Map.of()));
            assertThat(String.valueOf(last(map, "result"))).contains("setpoint");
            for (String operation : List.of("identify", "doctor", "scan units", "site list", "version", "skills list",
                    "completion", "describe", "probe-write plan", "audit log")) {
                Map<String, Object> args = operation.equals("scan units") ? Map.of("units", "1-2")
                        : operation.equals("completion") ? Map.of("shell", "bash") : Map.of();
                assertThat(code(ui.end(ui.start(operation, args)))).as(operation).isZero();
            }
            assertThat(ui.refused("nothing", Map.of(), null).statusCode()).isEqualTo(400);
            assertThat(ui.refused("read", Map.of("file", "x"), null).body()).contains("unknown argument");
            Map<String, Object> line = ui.ok("/api/line", Map.of("operation", "write", "arguments",
                    Map.of("point", "setpoint", "values", List.of("2 5")), "place", ui.info().get("place")));
            assertThat(line.get("line")).isEqualTo("modbus --site=plant write setpoint '2 5'");
        }
    }

    @Test
    void aWatchRunsUntilItIsStoppedAndTheNumberOfJobsIsLimited() throws Exception {
        try (TestSite site = site(); Ui ui = new Ui(site.host(), "--site", "plant", "ui")) {
            List<Integer> all = new ArrayList<>();
            for (int i = 0; i < Jobs.MAX_RUNNING; i++) {
                all.add(ui.start("watch", Map.of("points", List.of("setpoint"), "poll", "200ms")));
            }
            assertThat(ui.refused("ping", Map.of(), null).body()).contains("8 tasks run already");
            assertThat(ui.post("/api/settings", Map.of("timeout", "2s")).statusCode()).isEqualTo(409);
            ui.until(all.get(0), e -> e.type().equals("line"));
            for (int job : all) {
                ui.cancel(job);
            }
            for (int job : all) {
                assertThat(ui.end(job)).isNotEmpty();
            }
            List<Event> first = ui.end(all.get(0));
            String file = String.valueOf(first.stream().filter(e -> e.type().equals("file")).findFirst()
                    .orElseThrow().map().get("id"));
            HttpResponse<String> csv = ui.get("/api/files/" + file, ui.key());
            assertThat(csv.body()).startsWith("time,point,unit,address,value,error").contains("setpoint");
            assertThat(csv.headers().firstValue("Content-Disposition")).contains("attachment; filename=\"watch.csv\"");
            assertThat(ui.ok("/api/settings", Map.of("timeout", "2s", "retries", 1, "unit", "2")).get("unit"))
                    .isEqualTo(JsonReader.readObject("{\"a\":2}").get("a"));
            assertThat(ui.post("/api/settings", Map.of("timeout", "9h")).statusCode()).isEqualTo(400);
            assertThat(ui.post("/api/settings", Map.of("site", "none")).statusCode()).isEqualTo(400);
            // Old jobs go; the newest stay.
            for (int i = 0; i < Jobs.MAX_KEPT + 3; i++) {
                ui.end(ui.start("version", Map.of()));
            }
            assertThat(ui.post("/api/jobs/cancel", Map.of("job", all.get(0))).statusCode()).isEqualTo(400);
            assertThat(ui.get("/api/files/" + file, ui.key()).statusCode()).isEqualTo(404);
        }
    }

    @Test
    void theOpenStreamsAreLimited() throws Exception {
        try (TestSite site = site(); Ui ui = new Ui(site.host(), "--site", "plant", "ui")) {
            List<HttpResponse<InputStream>> open = new ArrayList<>();
            for (int i = 0; i <= UiServer.MAX_STREAMS; i++) {
                open.add(ui.http.send(HttpRequest.newBuilder(URI.create(ui.base + "/api/events"))
                        .header("Cookie", ui.key()).build(), HttpResponse.BodyHandlers.ofInputStream()));
            }
            assertThat(open).extracting(HttpResponse::statusCode).containsExactly(200, 200, 200, 200, 429);
            // The place of a page that was left is free again.
            open.get(0).body().close();
            assertThat(ui.end(ui.start("version", Map.of()))).isNotEmpty();
        }
    }

    @Test
    void theEventsOfAJobAreBoundedAndTheImportantOnesStay() {
        Job job = new Job(1, Operations.find("watch").orElseThrow(), "plant", new Desk.Place("plant",
                "", List.of(), List.of(), List.of(), List.of(), false, java.util.Optional.empty(), 1, 1), 1, true,
                "modbus watch",
                "2026-01-01T00:00:00Z", new java.util.concurrent.atomic.AtomicLong(), () -> { });
        job.event("result", "kept");
        for (int i = 0; i < Job.MAX_EVENTS * 2; i++) {
            job.event("line", i);
        }
        List<Job.Event> all = new ArrayList<>();
        job.after(0, all);
        assertThat(all).hasSizeLessThanOrEqualTo(Job.MAX_EVENTS);
        assertThat(all).extracting(Job.Event::type).contains("state", "result", "dropped");
        // Only the newest count stays, and it comes while the job runs.
        assertThat(all.stream().filter(e -> e.type().equals("dropped")).toList()).singleElement()
                .extracting(Job.Event::json).asString().contains("\"data\":" + job.json().get("dropped"));
        assertThat(((Number) job.json().get("dropped")).longValue()).isGreaterThanOrEqualTo(Job.MAX_EVENTS);
        // A stop that comes first runs the action that is registered later.
        job.stop();
        AtomicReference<String> ran = new AtomicReference<>();
        job.onStop("late", () -> ran.set("yes"));
        org.junit.jupiter.api.Assertions.assertTimeout(Duration.ofSeconds(5), () -> {
            while (ran.get() == null) {
                Thread.sleep(5);
            }
        });
    }

    // ---- changes

    @Test
    void aChangeIsSentOnlyAfterTheAnswerAndOnlyWhenItIsTheSame() throws Exception {
        try (TestSite site = site(); Ui ui = new Ui(site.host(), "--site", "plant", "ui")) {
            Map<String, Object> write = Map.of("point", "setpoint", "values", List.of("42"));
            int job = ui.start("write", write);
            Map<String, Object> q = ui.question(job);
            assertThat(text(q.get("changes"))).contains("\"before\":[200]", "\"after\":[420]", "\"beforeValue\":20",
                    "\"afterValue\":42", "\"point\":\"setpoint\"");
            assertThat(value(site, "setpoint")).isEqualTo("20");
            assertThat(ui.answer(job, "other", true, null).statusCode()).isEqualTo(409);
            assertThat(ui.answer(job, q.get("id"), true, null).statusCode()).isEqualTo(200);
            assertThat(ui.answer(job, q.get("id"), true, null).statusCode()).isEqualTo(409);
            assertThat(text(last(ui.end(job), "outcome"))).contains("\"sent\":true");
            assertThat(value(site, "setpoint")).isEqualTo("42");
            assertThat(Files.readString(dir.resolve("state/audit.jsonl"))).contains("\"via\":\"ui\"");

            int no = ui.start("write", Map.of("point", "setpoint", "values", List.of("43")));
            ui.answer(no, ui.question(no).get("id"), false, null);
            assertThat(text(last(ui.end(no), "outcome"))).contains("Not confirmed");

            // The value before changes between the plan and the answer.
            int stale = ui.start("write", Map.of("point", "setpoint", "values", List.of("44")));
            Map<String, Object> old = ui.question(stale);
            assertThat(site.run("--site", "plant", "write", "setpoint", "45", "--yes").code()).isZero();
            ui.answer(stale, old.get("id"), true, null);
            assertThat(text(last(ui.end(stale), "outcome"))).contains("not the one that you confirmed");
            assertThat(value(site, "setpoint")).isEqualTo("45");

            // A cancel while the question is open means no.
            int cancelled = ui.start("write", Map.of("point", "setpoint", "values", List.of("46")));
            ui.question(cancelled);
            ui.cancel(cancelled);
            assertThat(code(ui.end(cancelled))).isEqualTo(5);
            // A value that looks like an option stays a value.
            assertThat(code(ui.end(ui.start("write", Map.of("point", "setpoint", "values", List.of("--yes"))))))
                    .isEqualTo(2);
            assertThat(value(site, "setpoint")).isEqualTo("45");
        }
    }

    @Test
    void aStrongChangeNeedsTheNameOfTheDevice() throws Exception {
        try (TestSite site = site(); Ui ui = new Ui(site.host(), "--site", "plant", "ui")) {
            List<Event> taken = ui.end(ui.start("snapshot", Map.of("ranges", List.of("hr:0-1"), "save", true)));
            String file = String.valueOf(((Map<?, ?>) last(taken, "file")).get("id"));
            assertThat(site.run("--site", "plant", "write", "setpoint", "30", "--yes").code()).isZero();
            int job = ui.start("restore", Map.of("snapshot", file));
            Map<String, Object> q = ui.question(job);
            assertThat(q.get("typed")).isEqualTo(true);
            for (String wrong : Arrays.asList(null, "", "Plant", "plant ")) {
                assertThat(ui.answer(job, q.get("id"), true, wrong).body()).contains("type the name plant");
            }
            assertThat(ui.answer(job, q.get("id"), true, "plant").statusCode()).isEqualTo(200);
            assertThat(code(ui.end(job))).isZero();
            assertThat(value(site, "setpoint")).isEqualTo("20");

            assertThat(ui.refused("site remove", Map.of("site", "plant"), null).body()).contains("type the name");
            assertThat(ui.refused("site add", Map.of("site", "plant", "tcp", "127.0.0.1:1", "force", true), "x")
                    .statusCode()).isEqualTo(400);
            assertThat(ui.refused("gateway run", Map.of("units", "1", "allowWrite", List.of("127.0.0.1")), null)
                    .statusCode()).isEqualTo(400);
        }
    }

    @Test
    void aCheckoutHoldsTheChangesAndWritesTheValuesBack() throws Exception {
        try (TestSite site = site(); Ui ui = new Ui(site.host(), "--site", "plant", "ui")) {
            String plan = ui.upload("plan.yaml", """
                    points:
                      - {name: One, command: {point: setpoint, value: 25}}
                      - {name: Two, command: {point: mode, value: 3}, expect: {point: mode, value: 9}, settle: 60s}
                    """);
            int job = ui.start("checkout", Map.of("plan", plan, "report", true, "junit", true));
            Map<String, Object> q = ui.question(job);
            assertThat((List<?>) q.get("changes")).hasSize(2);
            assertThat(ui.refused("checkout", Map.of("plan", plan), null).body()).contains("changes a device");
            ui.answer(job, q.get("id"), true, null);
            ui.until(job, e -> text(e.data()).contains("\"name\":\"One\""));
            // A read goes on, and a second page sees the same job.
            assertThat(code(ui.end(ui.start("read", Map.of("points", List.of("setpoint")))))).isZero();
            ui.cancel(job);
            List<Event> all = ui.end(job);
            assertThat(value(site, "setpoint")).isEqualTo("20");
            assertThat(value(site, "mode")).isEqualTo("1");
            assertThat(all.stream().filter(e -> e.type().equals("file")).map(e -> e.map().get("name")))
                    .contains("checkout.html", "checkout.xml");
            Map<?, ?> report = (Map<?, ?>) all.stream().filter(e -> e.type().equals("file")).map(Event::data)
                    .filter(d -> text(d).contains("checkout.html")).findFirst().orElseThrow();
            assertThat(ui.get("/api/files/" + report.get("id"), ui.key()).body()).contains("Monindo");
            HttpResponse<byte[]> all1 = ui.http.send(HttpRequest.newBuilder(URI.create(ui.base + "/api/archives/" + job))
                    .header("Cookie", ui.key()).build(), HttpResponse.BodyHandlers.ofByteArray());
            List<String> names = new ArrayList<>();
            try (java.util.zip.ZipInputStream zip = new java.util.zip.ZipInputStream(
                    new java.io.ByteArrayInputStream(all1.body()))) {
                for (var e = zip.getNextEntry(); e != null; e = zip.getNextEntry()) {
                    names.add(e.getName());
                }
            }
            assertThat(names).containsExactlyInAnyOrder("checkout.html", "checkout.xml");
            assertThat(ui.get("/api/archives/999", ui.key()).statusCode()).isEqualTo(404);
            assertThat(ui.get("/api/archives/" + job, null).statusCode()).isEqualTo(401);
        }
    }

    @Test
    void theEndOfUiWritesTheValuesBack() throws Exception {
        try (TestSite site = site()) {
            try (Ui ui = new Ui(site.host(), "--site", "plant", "ui")) {
                String plan = ui.upload("plan.yaml", """
                        points:
                          - {name: One, command: {point: mode, value: 3}, expect: {point: mode, value: 9}, settle: 60s}
                        """);
                int job = ui.start("checkout", Map.of("plan", plan));
                ui.answer(job, ui.question(job).get("id"), true, null);
                long end = System.nanoTime() + Duration.ofSeconds(10).toNanos();
                while (!value(site, "mode").equals("3") && System.nanoTime() < end) {
                    Thread.sleep(20);
                }
                assertThat(value(site, "mode")).isEqualTo("3");
            }
            assertThat(value(site, "mode")).isEqualTo("1");
        }
    }

    @Test
    void readOnlyRefusesEachChange() throws Exception {
        try (TestSite site = site(); Ui ui = new Ui(site.host(), "--site", "plant", "--read-only", "ui")) {
            assertThat(ui.err.toString()).contains("Changes are refused");
            assertThat(ui.get("/api/info", ui.key()).body()).contains("\"readOnly\":\"");
            for (Map.Entry<String, Map<String, Object>> e : Map.<String, Map<String, Object>>of("write",
                    Map.of("point", "setpoint", "values", List.of("1")), "mask-write", Map.of("point", "hr:1", "set",
                    List.of("1")), "raw", Map.of("function", 65), "probe-write", Map.of("points", List.of("mode")),
                    "diag control", Map.of("action", "restart")).entrySet()) {
                assertThat(code(ui.end(ui.start(e.getKey(), e.getValue())))).as(e.getKey()).isEqualTo(5);
            }
            // The page cannot take the lock off, also with a site that has none.
            assertThat(text(ui.ok("/api/settings", Map.of("site", "plant", "readOnly", false))))
                    .doesNotContain("\"readOnly\":null");
            assertThat(site.writes).isEmpty();
            // A new site does not get the lock of the session.
            assertThat(code(ui.end(ui.start("site add", Map.of("site", "two", "tcp", "127.0.0.1:1"))))).isZero();
            assertThat(site.run("site", "show", "two").out()).contains("\"readOnly\": false");
        }
    }

    // ---- servers and local operations

    @Test
    void aGatewayWithWritesHoldsItsTarget() throws Exception {
        try (TestSite site = site(); Ui ui = new Ui(site.host(), "--site", "plant", "ui")) {
            int port = freePort();
            int job = ui.start("gateway run", Map.of("units", "1", "listen", "127.0.0.1:" + port, "allowWrite",
                    List.of("127.0.0.1")), "plant");
            ui.until(job, e -> e.type().equals("progress") && "listening".equals(e.map().get("kind")));
            assertThat(ui.refused("write", Map.of("point", "mode", "values", List.of("2")), null).body())
                    .contains("is a gateway");
            assertThat(site.run("--tcp", "127.0.0.1:" + port, "-u", "1", "write", "hr:1", "5", "--yes").code())
                    .isZero();
            List<Event> seen = ui.until(job, e -> e.type().equals("progress")
                    && "write".equals(e.map().get("kind")));
            assertThat(text(last(seen, "progress"))).contains("\"sent\"", "\"client\":\"127.0.0.1\"");
            ui.cancel(job);
            assertThat(code(ui.end(job))).isZero();
            assertThat(ui.refused("write", Map.of("point", "mode", "values", List.of("2")), null).statusCode())
                    .isEqualTo(200);
        }
    }

    @Test
    void thePageRunsOnlyTheConfigurationsOfTheStart() throws Exception {
        try (TestSite site = site()) {
            site.file("serve.yaml", "points:\n  - {name: x, address: \"hr:0\", value: 1}\n");
            try (Ui ui = new Ui(site.host(), "--site", "plant", "ui", "--serve-config", "serve.yaml")) {
                assertThat(ui.get("/api/info", ui.key()).body()).contains("\"serveFiles\":[\"serve.yaml\"]");
                assertThat(code(ui.end(ui.start("serve check", Map.of("config", 0))))).isZero();
                int job = ui.start("serve", Map.of("config", 0, "listen", "127.0.0.1:" + freePort(), "metrics",
                        "127.0.0.1:" + freePort()));
                ui.until(job, e -> e.type().equals("progress") && "metrics".equals(e.map().get("kind")));
                ui.cancel(job);
                assertThat(code(ui.end(job))).isZero();
                assertThat(ui.refused("serve", Map.of("config", 1), null).statusCode()).isEqualTo(400);
                assertThat(ui.refused("serve", Map.of("config", ui.upload("evil.yaml", "points: []")), null)
                        .statusCode()).isEqualTo(400);
                int sim = ui.start("sim", Map.of("map", true, "listen", "127.0.0.1:" + freePort()));
                ui.until(sim, e -> e.type().equals("progress") && "listening".equals(e.map().get("kind")));
                ui.cancel(sim);
                assertThat(code(ui.end(sim))).isZero();
            }
        }
    }

    @Test
    void certificatesAndFilesHaveNamesAndNoPaths() throws Exception {
        try (TestSite site = site(); Ui ui = new Ui(site.host(), "--site", "plant", "ui")) {
            List<Event> made = ui.end(ui.start("tls cert", Map.of("set", "bench", "server", List.of("127.0.0.1"),
                    "client", List.of("hmi"))));
            assertThat(code(made)).isZero();
            assertThat(made).noneMatch(e -> e.type().equals("file"));
            assertThat(text(ui.ok("/api/refresh", Map.of()).get("certificates")))
                    .isEqualTo("[\"bench/hmi\",\"bench/server\"]");
            for (String wrong : List.of("../x", "/etc", "a/b", ".hidden")) {
                assertThat(ui.refused("tls cert", Map.of("set", wrong), null).statusCode()).as(wrong).isEqualTo(400);
            }
            assertThat(ui.refused("sim", Map.of("tls", "/etc/passwd"), null).statusCode()).isEqualTo(400);
            assertThat(ui.refused("map check", Map.of("file", "../map.csv"), null).statusCode()).isEqualTo(400);
            String bad = ui.upload("bad.csv", "name,address\nx,zz:1\n");
            assertThat(text(last(ui.end(ui.start("map check", Map.of("file", bad))), "result")))
                    .contains("\"line\":2", "modbus-cli/map-check/2");
            String good = ui.upload("good.csv", MAP + "extra,1,hr:2,uint16,,,,,\n");
            assertThat(code(ui.end(ui.start("map import", Map.of("file", good))))).isZero();
            assertThat(text(ui.ok("/api/refresh", Map.of()).get("points"))).contains("extra");
            HttpResponse<String> large = ui.send("/api/uploads?name=x", "application/octet-stream",
                    new byte[Store.MAX_UPLOAD + 1], "Origin", ui.base);
            assertThat(large.statusCode()).isEqualTo(413);
            assertThat(ui.send("/api/uploads", "application/octet-stream", new byte[1], "Origin", ui.base)
                    .statusCode()).isEqualTo(415);
            assertThat(ui.send("/api/uploads?name=x", "application/octet-stream", new byte[1]).statusCode())
                    .isEqualTo(403);
        }
    }

    @Test
    void theUploadsAreLimitedInAll() throws Exception {
        try (Store store = new Store(dir.resolve("s"))) {
            byte[] most = new byte[Store.MAX_UPLOAD];
            for (int i = 0; i < Store.MAX_TOTAL / Store.MAX_UPLOAD; i++) {
                store.upload("x", most);
            }
            assertThat(org.assertj.core.api.Assertions.catchThrowable(() -> store.upload("x", new byte[1])))
                    .isInstanceOf(IllegalStateException.class);
            Path link = store.directory(1).resolve("link");
            Files.createSymbolicLink(link, dir);
            assertThat(store.result(link, 1)).isEmpty();
        }
        assertThat(Objects.requireNonNull(dir.resolve("s").toFile().list())).isEmpty();
        assertThat(dir).exists();
    }
}
