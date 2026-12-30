package com.monindo.protocol.modbus.cli.serve;

import com.monindo.protocol.modbus.server.ConnectionPolicy;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.nio.channels.ServerSocketChannel;
import java.nio.channels.SocketChannel;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * {@code GET /metrics} in the Prometheus text format, over HTTP/1.1. It has no authentication: the operator chooses
 * the address and the clients. It answers this computer and the clients that its policy accepts; any other client gets
 * 403. Each answer closes its connection.
 *
 * <p>A client cannot hold the endpoint. It serves at most {@value #MAX_CLIENTS} clients at the same time. For one
 * more client, it closes the client that waited longest to send its request or to take its answer: clients that send
 * nothing cannot keep the others out. It does not close a client while it makes the answer of that client; when all
 * the clients are in this state, it closes the new client with no answer. It serves at most {@value #MAX_REFUSED}
 * clients that the policy refuses, and closes one more with no answer. It closes a client that does not send its
 * request and take its answer in 10 seconds, or in 2 seconds for a client that the policy refuses. The head of a
 * request is at most {@value #MAX_HEAD} bytes.
 */
public final class MetricsEndpoint implements AutoCloseable {

    /** The clients that it serves at the same time. */
    static final int MAX_CLIENTS = 8;
    /** The clients that the policy refuses and that get their 403 at the same time. */
    static final int MAX_REFUSED = 2;
    /** The bytes of the head of a request at most. */
    static final int MAX_HEAD = 8192;

    private static final Duration CLIENT_TIME = Duration.ofSeconds(10);
    private static final Duration REFUSED_TIME = Duration.ofSeconds(2);
    /** How long a new client waits for the place of the client that the endpoint closed for it. */
    private static final long GIVE_WAY_MILLIS = 250;
    private static final int BACKLOG = 8;
    /** What it reads after the answer, so that the close does not reset the connection before the client has it. */
    private static final int MAX_AFTER = 64 * 1024;
    private static final int AFTER_MILLIS = 1000;
    private static final DateTimeFormatter DATE = DateTimeFormatter
            .ofPattern("EEE, dd MMM yyyy HH:mm:ss 'GMT'", Locale.US).withZone(ZoneOffset.UTC);

    private final ServerSocketChannel server;
    private final InetSocketAddress address;
    private final Predicate<InetAddress> readers;
    private final Supplier<String> body;
    private final Duration clientTime;
    private final Semaphore clients = new Semaphore(MAX_CLIENTS);
    private final Semaphore refused = new Semaphore(MAX_REFUSED);
    /** The clients that may read and that the endpoint waits for, the one that waited longest first. */
    private final ArrayDeque<SocketChannel> served = new ArrayDeque<>(MAX_CLIENTS);
    private final ScheduledThreadPoolExecutor timer = new ScheduledThreadPoolExecutor(1, r -> {
        Thread t = new Thread(r, "modbus-serve-metrics-timer");
        t.setDaemon(true);
        return t;
    });
    private final ExecutorService work = Executors.newThreadPerTaskExecutor(
            Thread.ofVirtual().name("modbus-serve-metrics-", 0).factory());
    private volatile boolean closed;

    private MetricsEndpoint(ServerSocketChannel server, InetSocketAddress address, Predicate<InetAddress> readers,
            Supplier<String> body, Duration clientTime) {
        this.server = server;
        this.address = address;
        this.readers = readers;
        this.body = body;
        this.clientTime = clientTime;
        timer.setRemoveOnCancelPolicy(true);
    }

    /**
     * Starts the endpoint.
     *
     * @param address where to listen
     * @param readers the clients that may read, besides this computer
     * @param body gives the text of one answer
     * @return the endpoint
     * @throws IOException when the address cannot be used
     */
    public static MetricsEndpoint start(InetSocketAddress address, ConnectionPolicy readers, Supplier<String> body)
            throws IOException {
        return start(address, peer -> peer.isLoopbackAddress() || readers.accepts(peer), body, CLIENT_TIME);
    }

    /**
     * Starts the endpoint with its own time limit.
     *
     * @param address where to listen
     * @param readers whether a client may read
     * @param body gives the text of one answer
     * @param clientTime the longest time of one client
     * @return the endpoint
     * @throws IOException when the address cannot be used
     */
    static MetricsEndpoint start(InetSocketAddress address, Predicate<InetAddress> readers, Supplier<String> body,
            Duration clientTime) throws IOException {
        ServerSocketChannel server = ServerSocketChannel.open();
        MetricsEndpoint endpoint;
        try {
            server.bind(address, BACKLOG);
            if (!(server.getLocalAddress() instanceof InetSocketAddress bound)) {
                throw new IOException("not an address of the Internet protocol");
            }
            endpoint = new MetricsEndpoint(server, bound, readers, body, clientTime);
        } catch (IOException | RuntimeException e) {
            server.close();
            throw e;
        }
        Thread acceptor = new Thread(endpoint::accept, "modbus-serve-metrics");
        acceptor.setDaemon(true);
        acceptor.start();
        return endpoint;
    }

    private void accept() {
        while (!closed) {
            SocketChannel client;
            try {
                client = server.accept();
            } catch (IOException e) {
                if (closed || !server.isOpen()) {
                    return;
                }
                // For example no free file descriptor: wait, then accept again.
                LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(100));
                continue;
            }
            dispatch(client);
        }
    }

    /** Gives a client its thread and its time limit, or closes it when it gets no place. */
    private void dispatch(SocketChannel client) {
        boolean reader;
        try {
            reader = client.getRemoteAddress() instanceof InetSocketAddress peer && readers.test(peer.getAddress());
        } catch (IOException | RuntimeException e) {
            close(client);
            return;
        }
        Semaphore slots = reader ? clients : refused;
        if (!(reader ? place(client) : slots.tryAcquire())) {
            close(client);
            return;
        }
        Duration time = reader || clientTime.compareTo(REFUSED_TIME) < 0 ? clientTime : REFUSED_TIME;
        try {
            ScheduledFuture<?> limit = timer.schedule(() -> close(client), time.toMillis(), TimeUnit.MILLISECONDS);
            work.execute(() -> {
                try {
                    serve(client, reader);
                } finally {
                    limit.cancel(false);
                    leave(client);
                    slots.release();
                }
            });
        } catch (RejectedExecutionException e) {
            // The endpoint closes.
            leave(client);
            slots.release();
        }
    }

    /**
     * Takes a place for a client that may read. When no place is free, it closes the client that waited longest and
     * waits a short time for its place: the number of clients that are served never passes the limit.
     */
    private boolean place(SocketChannel client) {
        if (!clients.tryAcquire()) {
            SocketChannel first;
            synchronized (served) {
                first = served.pollFirst();
            }
            if (first != null) {
                close(first);
            }
            try {
                if (!clients.tryAcquire(GIVE_WAY_MILLIS, TimeUnit.MILLISECONDS)) {
                    return false;
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
        waits(client, true);
        return true;
    }

    /** Says whether the endpoint waits for a client, which then can give its place to a new one. */
    private void waits(SocketChannel client, boolean waits) {
        synchronized (served) {
            if (waits) {
                served.addLast(client);
            } else {
                served.remove(client);
            }
        }
    }

    private void leave(SocketChannel client) {
        waits(client, false);
        close(client);
    }

    private void serve(SocketChannel client, boolean reader) {
        try {
            Socket socket = client.socket();
            InputStream in = socket.getInputStream();
            String line = requestLine(in);
            byte[] answer;
            if (reader) {
                // No new client takes the place of this one while its answer is made.
                waits(client, false);
                try {
                    answer = answer(line);
                } finally {
                    waits(client, true);
                }
            } else {
                answer = answer(403, "Forbidden", false, null);
            }
            OutputStream out = socket.getOutputStream();
            out.write(answer);
            out.flush();
            socket.shutdownOutput();
            socket.setSoTimeout(AFTER_MILLIS);
            byte[] rest = new byte[4096];
            int total = 0;
            for (int n = in.read(rest); n >= 0 && total < MAX_AFTER; n = in.read(rest)) {
                total += n;
            }
        } catch (IOException e) {
            // The client went away, or the time limit closed it.
        }
    }

    /** The request line, or {@code null} when the head has no end in {@value #MAX_HEAD} bytes. */
    private static String requestLine(InputStream in) throws IOException {
        byte[] head = new byte[MAX_HEAD];
        int length = 0;
        int checked = 0;
        while (true) {
            for (; checked < length; checked++) {
                if (head[checked] == '\n' && checked > 0 && (head[checked - 1] == '\n'
                        || checked > 1 && head[checked - 1] == '\r' && head[checked - 2] == '\n')) {
                    String text = new String(head, 0, checked, StandardCharsets.ISO_8859_1);
                    return text.substring(0, text.indexOf('\n')).strip();
                }
            }
            if (length == head.length) {
                return null;
            }
            int n = in.read(head, length, head.length - length);
            if (n < 0) {
                return null;
            }
            length += n;
        }
    }

    /** The answer to a client that may read. */
    private byte[] answer(String requestLine) {
        String[] parts = requestLine == null ? new String[0] : requestLine.split(" ");
        if (parts.length != 3 || !parts[2].startsWith("HTTP/1.")) {
            return answer(400, "Bad Request", false, null);
        }
        String path;
        try {
            path = URI.create(parts[1]).getPath();
        } catch (IllegalArgumentException e) {
            return answer(400, "Bad Request", false, null);
        }
        if (!"/metrics".equals(path)) {
            return answer(404, "Not Found", false, null);
        }
        if (!"GET".equals(parts[0])) {
            return answer(405, "Method Not Allowed", true, null);
        }
        return answer(200, "OK", false, body.get().getBytes(StandardCharsets.UTF_8));
    }

    private static byte[] answer(int status, String reason, boolean allow, byte[] text) {
        StringBuilder head = new StringBuilder(256).append("HTTP/1.1 ").append(status).append(' ').append(reason)
                .append("\r\nDate: ").append(DATE.format(Instant.now()))
                .append("\r\nX-Content-Type-Options: nosniff\r\nConnection: close\r\n");
        if (allow) {
            head.append("Allow: GET\r\n");
        }
        if (text != null) {
            head.append("Content-Type: text/plain; version=0.0.4; charset=utf-8\r\n");
        }
        int length = text == null ? 0 : text.length;
        byte[] start = head.append("Content-Length: ").append(length).append("\r\n\r\n").toString()
                .getBytes(StandardCharsets.ISO_8859_1);
        byte[] all = new byte[start.length + length];
        System.arraycopy(start, 0, all, 0, start.length);
        if (text != null) {
            System.arraycopy(text, 0, all, start.length, length);
        }
        return all;
    }

    private static void close(java.nio.channels.Channel channel) {
        try {
            channel.close();
        } catch (IOException e) {
            // Closed all the same.
        }
    }

    /** The address in use. */
    public InetSocketAddress address() {
        return address;
    }

    @Override
    public void close() {
        closed = true;
        close(server);
        timer.shutdownNow();
        // The interrupt closes the connection of each client that is served.
        work.shutdownNow();
    }
}
