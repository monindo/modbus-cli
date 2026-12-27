package com.monindo.protocol.modbus.cli;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/** A line that several commands share, and the program that opens the browser. */
@Timeout(20)
class LineTest {

    private static final Duration SHORT = Duration.ofMillis(20);

    @Test
    void oneCommandTakesTheLineAlone() throws Exception {
        try (Line line = new Line()) {
            Runnable end = line.share();
            assertThat(line.share(SHORT)).isTrue();
            line.leave();
            assertThat(other(line)).isFalse();
            end.run();
            assertThat(line.alone(SHORT)).isTrue();
            assertThat(other(line)).isFalse();
            assertThat(CompletableFuture.supplyAsync(() -> shared(line)).get()).isFalse();
            line.end();
            assertThat(other(line)).isTrue();
        }
    }

    private static boolean other(Line line) throws Exception {
        return CompletableFuture.supplyAsync(() -> {
            try {
                boolean has = line.alone(SHORT);
                if (has) {
                    line.end();
                }
                return has;
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
        }).get();
    }

    private static boolean shared(Line line) {
        try {
            return line.share(SHORT);
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    void theProgramThatOpensTheBrowserIsFixed() {
        assertThat(Browser.command("Mac OS X")).isEqualTo(List.of("/usr/bin/open"));
        assertThat(Browser.command("Windows 11")).containsExactly("rundll32", "url.dll,FileProtocolHandler");
        assertThat(Browser.command("Linux")).isEqualTo(List.of("xdg-open"));
        assertThat(Path.of(Browser.command("Mac OS X").get(0))).isAbsolute();
    }
}
