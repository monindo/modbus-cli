package com.monindo.protocol.modbus.cli.docs;

import static org.assertj.core.api.Assertions.assertThat;

import com.monindo.protocol.modbus.cli.serve.ServeConfig;
import com.monindo.protocol.modbus.kb.Kb;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * The static part of the container image: what the release tools and the users rely on. {@code container/smoke.sh}
 * tests the image itself; it needs Docker, so the build does not run it.
 */
class ContainerTest {

    private static final Pattern LABEL = Pattern.compile("org\\.opencontainers\\.image\\.([a-z.]+)=\"([^\"]*)\"");

    private static String read(String path) throws IOException {
        return Files.readString(Kb.basedir().resolve(path), StandardCharsets.UTF_8);
    }

    /** The instructions of the Dockerfile: no comments, continued lines joined, single spaces. */
    private static List<String> instructions() throws IOException {
        String text = read("container/Dockerfile").replaceAll("(?m)^#.*\\R", "").replaceAll("\\\\\\R\\s*", "");
        return text.lines().map(l -> l.strip().replaceAll(" +", " ")).filter(l -> !l.isEmpty()).toList();
    }

    private static List<String> all(String name) throws IOException {
        return instructions().stream().filter(l -> l.startsWith(name + " "))
                .map(l -> l.substring(name.length() + 1)).toList();
    }

    @Test
    void theBaseImageIsPinnedAndTheBuildNeedsTheJarOnly() throws IOException {
        assertThat(all("FROM")).singleElement().asString()
                .matches("eclipse-temurin:21-jre-jammy@sha256:[0-9a-f]{64}");
        assertThat(all("COPY")).containsExactly("modbus.jar /opt/modbus/modbus.jar");
        assertThat(all("ADD")).isEmpty();
        assertThat(String.join("\n", instructions())).doesNotContain("apt-get", "curl", "wget", "TARGETPLATFORM",
                "TARGETARCH");
    }

    @Test
    void theImageRunsServeWithoutPrivilegesAndRefusesWrites() throws IOException {
        assertThat(all("USER")).containsExactly("10001:10001");
        assertThat(all("EXPOSE")).containsExactly("1502/tcp");
        assertThat(all("ENV")).containsExactly("MODBUS_CONFIG_DIR=/etc/modbus MODBUS_STATE_DIR=/var/lib/modbus");
        assertThat(all("ENTRYPOINT")).containsExactly("[\"modbus\"]");
        assertThat(all("CMD")).containsExactly("[\"serve\", \"/etc/modbus/serve.yaml\", \"--listen\", "
                + "\"0.0.0.0:1502\", \"--allow-from\", \"10.0.0.0/8\", \"--allow-from\", \"172.16.0.0/12\", "
                + "\"--allow-from\", \"192.168.0.0/16\"]");
        assertThat(all("HEALTHCHECK")).isEmpty();
        assertThat(all("RUN")).singleElement().asString().contains("exec java -jar /opt/modbus/modbus.jar",
                "--uid 10001", "--shell /usr/sbin/nologin", "chown 10001:10001 /var/lib/modbus");
        assertThat(read("container/Dockerfile")).doesNotContain("--allow-write", "--metrics");
    }

    @Test
    void theLabelsAndTheBuildArgumentsAreThere() throws IOException {
        assertThat(all("ARG")).containsExactly("VERSION=dev", "REVISION=unknown", "CREATED=1970-01-01T00:00:00Z");
        Matcher m = LABEL.matcher(String.join(" ", all("LABEL")));
        List<String> labels = m.results().map(r -> r.group(1) + "=" + r.group(2)).toList();
        assertThat(labels).hasSize(9).contains("title=modbus-cli", "vendor=Monindo", "licenses=AGPL-3.0-only",
                "source=https://github.com/monindo/modbus-cli", "version=$VERSION", "revision=$REVISION",
                "created=$CREATED", "base.name=docker.io/library/eclipse-temurin:21-jre-jammy")
                .anyMatch(l -> l.matches("description=.+"));
    }

    @Test
    void theConfigurationOfTheSmokeTestIsValidAndHasAWritablePoint() throws IOException {
        Path file = Kb.basedir().resolve("container/smoke/serve.yaml");
        ServeConfig config = ServeConfig.parse(read("container/smoke/serve.yaml"), "serve.yaml", file.getParent(), 1);
        assertThat(config.points()).singleElement().satisfies(p -> assertThat(p.writable()).isTrue());
    }

    @Test
    void theGuideAndTheSmokeTestUseTheSameHardeningOptions() throws IOException {
        for (String page : List.of("docs/how-to/run-serve-as-a-service.md", "container/smoke.sh")) {
            assertThat(read(page)).as(page).contains("--read-only", "--tmpfs /tmp", "--cap-drop ALL",
                    "--security-opt no-new-privileges");
        }
    }
}
