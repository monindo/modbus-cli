package com.monindo.protocol.modbus.cli.serve;

import com.monindo.protocol.modbus.cli.config.Limits;
import com.monindo.protocol.modbus.cli.output.Text;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/** The one place that starts a program: {@code exec} sources and {@code on-write}. There is no shell. */
final class Scripts {

    private static final List<String> INHERITED = List.of("PATH", "LANG", "LC_ALL", "TZ", "SystemRoot");

    private Scripts() {
    }

    /**
     * The end of a run.
     *
     * @param ok whether the program ended with code 0, in time, with an output that is not too large
     * @param output the standard output
     * @param why the reason when not ok
     */
    record Result(boolean ok, String output, String why) {

        static Result failed(String why) {
            return new Result(false, "", why);
        }
    }

    static Result run(List<String> command, Map<String, String> env, Path directory, String input, Duration timeout) {
        ProcessBuilder builder = new ProcessBuilder(command).directory(directory.toFile())
                .redirectError(ProcessBuilder.Redirect.DISCARD);
        Map<String, String> environment = builder.environment();
        Map<String, String> own = Map.copyOf(environment);
        environment.clear();
        INHERITED.forEach(k -> {
            if (own.containsKey(k)) {
                environment.put(k, own.get(k));
            }
        });
        environment.putAll(env);
        Process process;
        try {
            process = builder.start();
        } catch (IOException e) {
            return Result.failed("the program cannot start: " + Text.oneLine(e.getMessage()));
        }
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        Thread reader = Thread.ofVirtual().start(() -> {
            try (InputStream in = process.getInputStream()) {
                byte[] buffer = new byte[4096];
                int n;
                while ((n = in.read(buffer)) >= 0) {
                    synchronized (output) {
                        if (output.size() <= Limits.SERVE_OUTPUT) {
                            output.write(buffer, 0, n);
                        }
                    }
                }
            } catch (IOException e) {
                // The program ended or was stopped.
            }
        });
        Thread writer = Thread.ofVirtual().start(() -> {
            try (OutputStream out = process.getOutputStream()) {
                out.write(input.getBytes(StandardCharsets.UTF_8));
            } catch (IOException e) {
                // The program does not read its input.
            }
        });
        try {
            if (!process.waitFor(timeout.toNanos(), TimeUnit.NANOSECONDS)) {
                stop(process);
                return Result.failed("the program did not end in time");
            }
            reader.join(Duration.ofSeconds(1));
            writer.join(Duration.ofSeconds(1));
            if (reader.isAlive()) {
                return Result.failed("the output did not end: a process that the program started still holds it");
            }
        } catch (InterruptedException e) {
            stop(process);
            Thread.currentThread().interrupt();
            return Result.failed("stopped");
        }
        if (process.exitValue() != 0) {
            return Result.failed("the program ended with code " + process.exitValue());
        }
        synchronized (output) {
            if (output.size() > Limits.SERVE_OUTPUT) {
                return Result.failed("the output is larger than " + Limits.SERVE_OUTPUT + " bytes");
            }
            return new Result(true, output.toString(StandardCharsets.UTF_8), "");
        }
    }

    private static void stop(Process process) {
        process.descendants().forEach(ProcessHandle::destroyForcibly);
        process.destroyForcibly();
    }
}
