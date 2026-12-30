package com.monindo.protocol.modbus.cli.serve;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;
import org.junit.jupiter.api.Test;

/** The metrics endpoint against clients that are slow, too many, refused or wrong. */
class MetricsEndpointTest {

    private static final String GET = "GET /metrics HTTP/1.1\r\nHost: localhost\r\n\r\n";
    private static final Duration LONG = Duration.ofSeconds(30);

    private static MetricsEndpoint endpoint(Predicate<InetAddress> readers, Duration clientTime) throws IOException {
        return MetricsEndpoint.start(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), readers,
                () -> "modbus_serve_points 1\n", clientTime);
    }

    private static Socket connect(MetricsEndpoint endpoint) throws IOException {
        Socket socket = new Socket(InetAddress.getLoopbackAddress(), endpoint.address().getPort());
        socket.setSoTimeout(10_000);
        return socket;
    }

    /** The whole answer to a request; an empty text when the endpoint closes the connection with no answer. */
    private static String answer(MetricsEndpoint endpoint, String request) {
        try (Socket socket = connect(endpoint)) {
            socket.getOutputStream().write(request.getBytes(StandardCharsets.ISO_8859_1));
            socket.getOutputStream().flush();
            return new String(socket.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return "";
        }
    }

    private static void eventually(MetricsEndpoint endpoint, String start) throws InterruptedException {
        long end = System.nanoTime() + Duration.ofSeconds(10).toNanos();
        while (!answer(endpoint, GET).startsWith(start)) {
            assertThat(System.nanoTime()).isLessThan(end);
            Thread.sleep(20);
        }
    }

    @Test
    void anAnswerHasItsHeadersAndClosesTheConnection() throws IOException {
        try (MetricsEndpoint endpoint = endpoint(peer -> true, LONG)) {
            assertThat(answer(endpoint, GET)).startsWith("HTTP/1.1 200 OK\r\n")
                    .contains("\r\nContent-Type: text/plain; version=0.0.4; charset=utf-8\r\n",
                            "\r\nContent-Length: 22\r\n", "\r\nConnection: close\r\n",
                            "\r\nX-Content-Type-Options: nosniff\r\n", "\r\nDate: ")
                    .endsWith("\r\n\r\nmodbus_serve_points 1\n");
            assertThat(answer(endpoint, "GET /metrics?x=1 HTTP/1.0\n\n")).startsWith("HTTP/1.1 200 OK\r\n");
            assertThat(answer(endpoint, "GET /other HTTP/1.1\r\n\r\n")).startsWith("HTTP/1.1 404 ");
            assertThat(answer(endpoint, "POST /metrics HTTP/1.1\r\nContent-Length: 3\r\n\r\nabc"))
                    .startsWith("HTTP/1.1 405 ").contains("\r\nAllow: GET\r\n", "\r\nContent-Length: 0\r\n");
        }
    }

    @Test
    void aRequestThatIsNotValidGets400() throws IOException {
        try (MetricsEndpoint endpoint = endpoint(peer -> true, LONG)) {
            for (String wrong : List.of("nonsense\r\n\r\n", "\r\n\r\n", "GET  /metrics HTTP/1.1\r\n\r\n",
                    "GET /metrics HTTP/2.0\r\n\r\n", "GET /met rics HTTP/1.1\r\n\r\n", "GET /%zz HTTP/1.1\r\n\r\n",
                    GET.replace("\r\n\r\n", "\r\nX: " + "a".repeat(MetricsEndpoint.MAX_HEAD) + "\r\n\r\n"))) {
                assertThat(answer(endpoint, wrong)).as(wrong.substring(0, Math.min(40, wrong.length())))
                        .startsWith("HTTP/1.1 400 ");
            }
        }
    }

    @Test
    void aClientThatThePolicyRefusesGets403() throws IOException {
        try (MetricsEndpoint endpoint = endpoint(peer -> false, LONG)) {
            assertThat(answer(endpoint, GET)).startsWith("HTTP/1.1 403 ").doesNotContain("modbus_serve");
            assertThat(answer(endpoint, "GET /other HTTP/1.1\r\n\r\n")).startsWith("HTTP/1.1 403 ");
        }
    }

    /** Whether the endpoint closed the connection of a client that got no answer. */
    private static boolean ended(Socket socket) {
        try {
            return socket.getInputStream().read() < 0;
        } catch (java.net.SocketTimeoutException e) {
            return false;
        } catch (IOException e) {
            return true;
        }
    }

    @Test
    void aSlowClientIsClosedAndDoesNotStopTheOthers() throws Exception {
        try (MetricsEndpoint endpoint = endpoint(peer -> true, Duration.ofMillis(1500));
                Socket slow = connect(endpoint)) {
            slow.getOutputStream().write("GET /metr".getBytes(StandardCharsets.ISO_8859_1));
            slow.getOutputStream().flush();
            assertThat(answer(endpoint, GET)).startsWith("HTTP/1.1 200 OK\r\n");
            // The time limit closes the client that does not complete its request: its read ends.
            assertThat(ended(slow)).as("the endpoint closed the slow client").isTrue();
        }
    }

    /** Clients that send nothing take all the places: a new client still gets its answer. */
    @Test
    void aNewClientTakesThePlaceOfTheClientThatWaitedLongest() throws Exception {
        List<Socket> held = new ArrayList<>();
        try (MetricsEndpoint endpoint = endpoint(peer -> true, LONG)) {
            try {
                for (int i = 0; i < MetricsEndpoint.MAX_CLIENTS; i++) {
                    held.add(connect(endpoint));
                }
                for (int more = 0; more < 3; more++) {
                    assertThat(answer(endpoint, GET)).as("client " + more).startsWith("HTTP/1.1 200 OK\r\n");
                }
                // The first client gave its place. The others kept theirs: the last one still gets its answer.
                assertThat(ended(held.get(0))).isTrue();
                Socket last = held.get(MetricsEndpoint.MAX_CLIENTS - 1);
                last.getOutputStream().write(GET.getBytes(StandardCharsets.ISO_8859_1));
                last.getOutputStream().flush();
                assertThat(new String(last.getInputStream().readAllBytes(), StandardCharsets.UTF_8))
                        .startsWith("HTTP/1.1 200 OK\r\n");
            } finally {
                for (Socket socket : held) {
                    socket.close();
                }
            }
        }
    }

    /** A client keeps its place while its answer is made: the answers in work are never more than the limit. */
    @Test
    void theAnswersInWorkAreNeverMoreThanTheLimit() throws Exception {
        CountDownLatch go = new CountDownLatch(1);
        AtomicInteger inWork = new AtomicInteger();
        AtomicInteger most = new AtomicInteger();
        List<Socket> busy = new ArrayList<>();
        try (MetricsEndpoint endpoint = MetricsEndpoint.start(
                new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), peer -> true, () -> {
                    most.accumulateAndGet(inWork.incrementAndGet(), Math::max);
                    try {
                        go.await(20, TimeUnit.SECONDS);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                    inWork.decrementAndGet();
                    return "modbus_serve_points 1\n";
                }, LONG)) {
            try {
                for (int i = 0; i < MetricsEndpoint.MAX_CLIENTS; i++) {
                    Socket socket = connect(endpoint);
                    socket.getOutputStream().write(GET.getBytes(StandardCharsets.ISO_8859_1));
                    socket.getOutputStream().flush();
                    busy.add(socket);
                }
                long end = System.nanoTime() + Duration.ofSeconds(10).toNanos();
                while (inWork.get() < MetricsEndpoint.MAX_CLIENTS) {
                    assertThat(System.nanoTime()).isLessThan(end);
                    Thread.sleep(10);
                }
                assertThat(answer(endpoint, GET)).isEmpty();
                assertThat(answer(endpoint, GET)).isEmpty();
                go.countDown();
                for (Socket socket : busy) {
                    assertThat(new String(socket.getInputStream().readAllBytes(), StandardCharsets.UTF_8))
                            .startsWith("HTTP/1.1 200 OK\r\n");
                }
                assertThat(most.get()).isEqualTo(MetricsEndpoint.MAX_CLIENTS);
            } finally {
                go.countDown();
                for (Socket socket : busy) {
                    socket.close();
                }
            }
            eventually(endpoint, "HTTP/1.1 200 ");
        }
    }

    @Test
    void oneRefusedClientMoreThanTheLimitIsClosedWithNoAnswer() throws Exception {
        List<Socket> held = new ArrayList<>();
        try (MetricsEndpoint endpoint = endpoint(peer -> false, LONG)) {
            try {
                for (int i = 0; i < MetricsEndpoint.MAX_REFUSED; i++) {
                    held.add(connect(endpoint));
                }
                assertThat(answer(endpoint, GET)).isEmpty();
            } finally {
                for (Socket socket : held) {
                    socket.close();
                }
            }
            // The clients that went away give their places back.
            eventually(endpoint, "HTTP/1.1 403 ");
        }
    }

    @Test
    void closeEndsTheClientsThatWait() throws Exception {
        MetricsEndpoint endpoint = endpoint(peer -> true, LONG);
        try (Socket waiting = connect(endpoint)) {
            waiting.getOutputStream().write('G');
            waiting.getOutputStream().flush();
            assertThat(answer(endpoint, GET)).startsWith("HTTP/1.1 200 OK\r\n");
            endpoint.close();
            assertThat(ended(waiting)).as("close ended the client").isTrue();
            assertThat(answer(endpoint, GET)).isEmpty();
        } finally {
            endpoint.close();
        }
    }
}
