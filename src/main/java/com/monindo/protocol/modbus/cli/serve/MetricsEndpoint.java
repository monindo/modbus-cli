package com.monindo.protocol.modbus.cli.serve;

import com.monindo.protocol.modbus.server.ConnectionPolicy;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Supplier;

/**
 * {@code GET /metrics} in the Prometheus text format. It has no authentication: the operator chooses the address and
 * the clients. It answers this computer and the clients that its policy accepts; any other client gets 403.
 */
public final class MetricsEndpoint implements AutoCloseable {

    private final HttpServer server;
    private final ExecutorService executor;

    private MetricsEndpoint(HttpServer server, ExecutorService executor) {
        this.server = server;
        this.executor = executor;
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
        HttpServer server = HttpServer.create(address, 8);
        ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "modbus-serve-metrics");
            t.setDaemon(true);
            return t;
        });
        server.setExecutor(executor);
        server.createContext("/", exchange -> answer(exchange, readers, body));
        server.start();
        return new MetricsEndpoint(server, executor);
    }

    private static void answer(HttpExchange exchange, ConnectionPolicy readers, Supplier<String> body)
            throws IOException {
        try (exchange; InputStream in = exchange.getRequestBody()) {
            in.readNBytes(4096);
            exchange.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
            InetAddress peer = exchange.getRemoteAddress().getAddress();
            if (!peer.isLoopbackAddress() && !readers.accepts(peer)) {
                exchange.sendResponseHeaders(403, -1);
                return;
            }
            if (!"/metrics".equals(exchange.getRequestURI().getPath())) {
                exchange.sendResponseHeaders(404, -1);
                return;
            }
            if (!"GET".equals(exchange.getRequestMethod())) {
                exchange.getResponseHeaders().set("Allow", "GET");
                exchange.sendResponseHeaders(405, -1);
                return;
            }
            byte[] text = body.get().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "text/plain; version=0.0.4; charset=utf-8");
            exchange.sendResponseHeaders(200, text.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(text);
            }
        }
    }

    /** The address in use. */
    public InetSocketAddress address() {
        return server.getAddress();
    }

    @Override
    public void close() {
        server.stop(0);
        executor.shutdownNow();
    }
}
