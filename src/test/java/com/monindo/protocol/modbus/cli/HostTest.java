package com.monindo.protocol.modbus.cli;

import static org.assertj.core.api.Assertions.assertThat;

import com.monindo.protocol.modbus.ModbusException;
import com.monindo.protocol.modbus.cli.config.SecureFiles;
import com.monindo.protocol.modbus.cli.config.Yaml;
import com.monindo.protocol.modbus.cli.safety.AuditTrail;
import com.monindo.protocol.modbus.cli.safety.Confirmer;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The host, the files and the exit codes. */
class HostTest {

    @TempDir
    Path dir;

    @Test
    void theSystemHostAndTheHookOfShutdown() {
        Host host = Host.system();
        assertThat(host.directory()).isAbsolute();
        assertThat(host.stdin()).isNotNull();
        assertThat(host.environment()).isNotNull();
        assertThat(host.withoutTerminal().confirmer().ask("?")).isEmpty();
        Runnable remove = host.onShutdown("test", () -> { });
        remove.run();
        remove.run();
        assertThat(host.forAgent("mcp", q -> java.util.Optional.empty()).agent()).contains("mcp");
        assertThat(host.forRequester("ui", q -> java.util.Optional.empty()).requester()).contains("ui");
        assertThat(Confirmer.yes("Y")).isTrue();
        assertThat(Confirmer.yes("no")).isFalse();
        assertThat(Confirmer.yes(null)).isFalse();
    }

    @Test
    void failuresHaveTheirExitCode() {
        assertThat(ExitCode.of(new CliException(ExitCode.REFUSED, "x"))).isEqualTo(ExitCode.REFUSED);
        assertThat(ExitCode.of(new IllegalStateException())).isEqualTo(ExitCode.INTERNAL);
        assertThat(ExitCode.of(new java.util.concurrent.CompletionException(new ModbusException("x") { })))
                .isEqualTo(ExitCode.INTERNAL);
    }

    @Test
    void theAuditTrailRotates() throws IOException {
        AuditTrail trail = new AuditTrail(dir.resolve("state"), "s", TestSite.CLOCK);
        Map<String, Object> line = new LinkedHashMap<>();
        line.put("request", "x".repeat(1 << 16));
        for (int i = 0; i < 200; i++) {
            trail.record(new LinkedHashMap<>(line));
        }
        try (var files = Files.list(dir.resolve("state"))) {
            assertThat(files.count()).isGreaterThan(1);
        }
    }

    @Test
    void filesAndYaml() throws IOException {
        Path file = dir.resolve("a/b.txt");
        SecureFiles.write(file, "x");
        SecureFiles.write(file, "y");
        assertThat(SecureFiles.read(file, 10)).isEqualTo("y");
        Files.writeString(file, "0123456789ab");
        for (Path bad : List.of(file, dir, dir.resolve("none"))) {
            assertThat(org.assertj.core.api.Assertions.catchThrowableOfType(IOException.class,
                    () -> SecureFiles.read(bad, 10))).satisfies(e -> assertThat(SecureFiles.reason(e)).isNotBlank());
        }
        for (String bad : new String[] {"a: [", "[1]", "a: 1\na: 2", "? [a]\n: 1",
            "a: " + "[".repeat(40) + "]".repeat(40)}) {
            assertThat(org.assertj.core.api.Assertions.catchThrowable(() -> Yaml.readMap(bad, "f")))
                    .as(bad).isInstanceOf(CliException.class);
        }
        assertThat(Yaml.readList("[a, b]", "f")).hasSize(2);
        Yaml.YamlMap m = Yaml.readMap("a: x\nb: {c: 1}\nd: true\n", "f");
        assertThat(m.bool("d")).contains(true);
        assertThat(m.text("a")).contains("x");
        assertThat(m.has("b")).isTrue();
        assertThat(org.assertj.core.api.Assertions.catchThrowable(() -> m.integer("a", 0, 1)))
                .isInstanceOf(CliException.class);
        assertThat(org.assertj.core.api.Assertions.catchThrowable(() -> m.bool("a")))
                .isInstanceOf(CliException.class);
        assertThat(org.assertj.core.api.Assertions.catchThrowable(
                () -> Yaml.readMap("z: 1", "f").noOtherKeys())).isInstanceOf(CliException.class);
    }

    /** The digits of a number such as 1e999999999 do not fit in the memory: a file cannot give it. */
    @Test
    void aNumberOfAFileHasBounds() {
        Yaml.YamlMap m = Yaml.readMap("a: 1.5\nb: 1e400\nc: 1e-400\nd: x\n", "f");
        assertThat(m.decimal("a")).contains(new java.math.BigDecimal("1.5"));
        assertThat(m.decimal("b")).isPresent();
        assertThat(m.decimal("c")).isPresent();
        assertThat(m.decimal("none")).isEmpty();
        assertThat(org.assertj.core.api.Assertions.catchThrowable(() -> m.decimal("d")))
                .isInstanceOf(CliException.class).hasMessageContaining("expected a number");
        for (String bad : new String[] {"1e401", "1e-401", "1e999999999", "-1e-999999999", "1" + "0".repeat(64)}) {
            assertThat(org.assertj.core.api.Assertions.catchThrowable(
                    () -> Yaml.readMap("a: " + bad, "f").decimal("a")))
                    .as(bad).isInstanceOf(CliException.class).hasMessageContaining("f:1").hasMessageContaining("a: the ");
        }
        assertThat(Yaml.number("on")).isEmpty();
        assertThat(Yaml.number("a".repeat(100))).isEmpty();
    }
}
