package com.monindo.protocol.modbus.cli.docs;

import static org.assertj.core.api.Assertions.assertThat;

import com.monindo.protocol.modbus.docs.DocChecks;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

/** The documents exist, are indexed, and their links resolve; public ones stay public. */
class DocsConsistencyTest {

    static final List<String> MANDATORY = List.of(
            "README.md", "AGENTS.md", "NOTICE", "LICENSE", "CHANGELOG.md", "CONTRIBUTING.md", "SECURITY.md",
            "docs/README.md", "docs/reference/commands.md", "internal/README.md", "internal/maintenance/DESIGN.md",
            "internal/modbus/knowledge-base-consumption.md", "internal/modbus/feature-matrix.md",
            "internal/modbus/building.md", "internal/security/SECURITY_DESIGN_DECISIONS.md",
            "internal/security/THREAT_MODEL.md", "internal/security/ATTACK_SURFACE.md",
            "internal/security/SECURITY_TEST_RESULTS.md");

    @Test
    void mandatoryDocumentsExistAndAreIndexed() throws IOException {
        DocChecks.mandatoryDocumentsExistAndAreIndexed(MANDATORY);
    }

    @Test
    void linksAndPathsResolve() throws IOException {
        DocChecks.linksAndPathsResolve();
    }

    @Test
    void publicDocumentsStayPublic() throws IOException {
        DocChecks.publicDocumentsStayPublic();
    }

    /** Until the first release, CHANGELOG.md may have no version section; then the shared check applies. */
    @Test
    void changelogIsCurrent() throws IOException {
        Path base = Path.of(System.getProperty("modbus.basedir", "."));
        String changelog = Files.readString(base.resolve("CHANGELOG.md"), StandardCharsets.UTF_8);
        String pom = Files.readString(base.resolve("pom.xml"), StandardCharsets.UTF_8);
        if (changelog.contains("\n## ") || !pom.contains("-SNAPSHOT</version>")) {
            DocChecks.changelogIsCurrent();
        }
        assertThat(changelog).startsWith("# Changelog\n");
    }
}
