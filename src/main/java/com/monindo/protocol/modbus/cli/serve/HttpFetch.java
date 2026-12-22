package com.monindo.protocol.modbus.cli.serve;

import com.monindo.protocol.modbus.cli.config.Limits;
import com.monindo.protocol.modbus.cli.output.Text;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** The HTTP GET of an {@code http} source: no redirect, a time limit for the whole answer, a size limit. */
final class HttpFetch implements AutoCloseable {

    private final HttpClient client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER)
            .connectTimeout(Duration.ofSeconds(10)).build();

    Scripts.Result get(URI url, Duration timeout) {
        HttpRequest request = HttpRequest.newBuilder(url).GET().timeout(timeout)
                .header("Accept", "application/json, text/plain;q=0.9, */*;q=0.1").build();
        CompletableFuture<HttpResponse<InputStream>> answer =
                client.sendAsync(request, HttpResponse.BodyHandlers.ofInputStream());
        CompletableFuture<Scripts.Result> result = answer.thenApplyAsync(response -> {
            try (InputStream body = response.body()) {
                if (response.statusCode() / 100 != 2) {
                    return Scripts.Result.failed("HTTP status " + response.statusCode());
                }
                byte[] bytes = body.readNBytes(Limits.SERVE_OUTPUT + 1);
                if (bytes.length > Limits.SERVE_OUTPUT) {
                    return Scripts.Result.failed("the answer is larger than " + Limits.SERVE_OUTPUT + " bytes");
                }
                return new Scripts.Result(true, new String(bytes, StandardCharsets.UTF_8), "");
            } catch (IOException e) {
                return Scripts.Result.failed("the answer cannot be read: " + Text.oneLine(e.getMessage()));
            }
        }, task -> Thread.ofVirtual().start(task));
        try {
            return result.get(timeout.toNanos(), TimeUnit.NANOSECONDS);
        } catch (TimeoutException e) {
            answer.cancel(true);
            answer.thenAccept(r -> {
                try {
                    r.body().close();
                } catch (IOException ignored) {
                    // The request is abandoned.
                }
            });
            return Scripts.Result.failed("no complete answer in time");
        } catch (InterruptedException e) {
            answer.cancel(true);
            Thread.currentThread().interrupt();
            return Scripts.Result.failed("stopped");
        } catch (ExecutionException e) {
            Throwable cause = e.getCause() == null ? e : e.getCause();
            return Scripts.Result.failed("no answer: " + cause.getClass().getSimpleName());
        }
    }

    @Override
    public void close() {
        client.shutdownNow();
    }
}
