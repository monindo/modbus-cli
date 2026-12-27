package com.monindo.protocol.modbus.cli;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** {@code site set} changes some keys of a profile and leaves the rest. */
class SiteSetTest {

    private static final String PROFILE = """
            # The north plant
            target: {tcp: "192.0.2.10"}
            unit: 3        # the boiler
            timeouts:
              request: 2s

              retries: 1

            # What the agent may do
            mcp:
              writable:
                - {point: setpoint, min: 0, max: 90}
            points:
            - {name: setpoint, address: "hr:0"}
            """;

    @TempDir
    Path dir;

    @Test
    void theRestOfTheFileStays() throws Exception {
        try (TestSite site = TestSite.start(dir)) {
            Path file = site.file("config/sites/plant.yaml", PROFILE);
            assertThat(site.run("site", "set", "plant", "--timeout", "5s", "--register-writes", "multiple").code())
                    .isZero();
            assertThat(Files.readString(file)).isEqualTo(PROFILE.replace("""
                    timeouts:
                      request: 2s

                      retries: 1
                    """, "timeouts: {request: 5s, retries: 1}\n") + "register-writes: multiple\n");
            assertThat(site.run("site", "set", "plant", "--unit", "4", "--retries", "0").code()).isZero();
            assertThat(site.run("site", "show", "plant").out()).contains("\"unit\": 4", "\"timeout\": \"5s\"",
                    "\"retries\": 0", "\"registerWrites\": \"multiple\"", "\"points\": 1", "setpoint");
        }
    }

    @Test
    void aFileThatItCannotChangeStaysAsItIs() throws Exception {
        try (TestSite site = TestSite.start(dir)) {
            String flow = "{target: {tcp: \"192.0.2.10\"}, unit: 1}\n";
            Path file = site.file("config/sites/flow.yaml", flow);
            CliRun run = site.run("site", "set", "flow", "--unit", "2");
            assertThat(run.code()).isEqualTo(2);
            assertThat(run.err()).contains("Nothing was changed");
            assertThat(Files.readString(file)).isEqualTo(flow);
            site.file("config/sites/locked.yaml", "read-only: true\n");
            assertThat(site.run("site", "set", "locked", "--unit", "2").code()).isEqualTo(5);
            site.file("config/sites/empty.yaml", "{}\n");
            assertThat(site.run("site", "set", "empty", "--unit", "2").code()).isZero();
            assertThat(site.run("site", "set", "empty").code()).isEqualTo(2);
            assertThat(site.run("site", "set", "empty", "--unit", "300").code()).isEqualTo(2);
            assertThat(site.run("site", "set", "empty", "--tcp", "192.0.2.1").code()).isEqualTo(2);
            assertThat(site.run("site", "set", "none", "--unit", "2").code()).isEqualTo(2);
        }
    }
}
