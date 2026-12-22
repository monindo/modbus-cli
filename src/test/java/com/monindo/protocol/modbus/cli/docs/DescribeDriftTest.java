package com.monindo.protocol.modbus.cli.docs;

import static org.assertj.core.api.Assertions.assertThat;

import com.monindo.protocol.modbus.cli.CliRun;
import com.monindo.protocol.modbus.cli.Host;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** The reference pages are what {@code modbus describe} writes. */
class DescribeDriftTest {

    @ParameterizedTest
    @CsvSource({"commands, commands.md", "limits, limits.md"})
    void theReferencePagesAreCurrent(String page, String name) throws IOException {
        CliRun r = CliRun.of(Host.system(), "describe", "--output", "md", "--page", page);
        assertThat(r.code()).as(r.err()).isZero();
        String text = r.out().replace(System.lineSeparator(), "\n");
        Path file = Path.of(System.getProperty("modbus.basedir", "."), "docs/reference", name);
        if (Boolean.getBoolean("modbus.regen")) {
            Files.writeString(file, text, StandardCharsets.UTF_8);
        }
        assertThat(Files.readString(file, StandardCharsets.UTF_8))
                .as("docs/reference/" + name + " is not current: run mvn -B test -Dtest=DescribeDriftTest "
                        + "-Dmodbus.regen=true")
                .isEqualTo(text);
    }

    @Test
    void theDescriptionIsJsonAndAWrongPageIsAUsageError() {
        assertThat(CliRun.of(Host.system(), "describe").out()).contains("modbus-cli/describe/1", "\"tables\"");
        assertThat(CliRun.of(Host.system(), "describe", "--output", "md", "--page", "other").code()).isEqualTo(2);
        assertThat(CliRun.of(Host.system(), "describe", "--page", "limits").code()).isEqualTo(2);
    }
}
