package com.monindo.protocol.modbus.cli;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The paths of the skills command, the dry runs and the faults of files. */
class MoreTest {

    @TempDir
    Path dir;

    @Test
    void skillsFollowTheAgentsOfAProject() throws IOException {
        try (TestSite site = TestSite.start(dir)) {
            assertThat(site.run("skills", "install").code()).isEqualTo(2);
            Files.createDirectories(dir.resolve(".git"));
            Files.createDirectories(dir.resolve(".claude"));
            assertThat(site.run("skills", "install").err()).contains("--agent");
            site.answer = Optional.of(false);
            assertThat(site.run("skills", "install").code()).isEqualTo(5);
            assertThat(site.run("skills", "install", "--dry-run").out()).contains("SKILL.md");
            site.answer = Optional.of(true);
            assertThat(site.run("skills", "install").code()).isZero();
            Path skill = dir.resolve(".claude/skills/modbus-cli/SKILL.md");
            assertThat(Files.exists(skill)).isTrue();
            Files.writeString(skill, "changed");
            assertThat(site.run("skills", "list", "--output", "table").out()).contains("claude");
            assertThat(site.run("skills", "list").out()).contains("\"agents\"");
            assertThat(site.run("skills", "update", "--output", "table").code()).isIn(0, 6);
            assertThat(Files.readString(skill)).isEqualTo("changed");
            assertThat(site.run("skills", "update", "--force").code()).isZero();
            assertThat(Files.readString(skill)).contains("Safety rules");
            Files.writeString(skill, "changed");
            assertThat(site.run("skills", "remove", "--output", "table").code()).isIn(0, 6);
            assertThat(Files.exists(skill)).isTrue();
            assertThat(site.run("skills", "remove", "--force").code()).isZero();
            assertThat(site.run("skills", "install", "--agent", "generic", "--scope", "user", "modbus-map").code())
                    .isZero();
            assertThat(site.run("skills", "install", "--agent", "auto", "--yes").code()).isZero();
            assertThat(site.run("skills", "update", "--scope", "user").code()).isZero();
            assertThat(site.run("skills", "install", "--agent", "x").code()).isEqualTo(2);
            assertThat(site.run("skills", "install", "--scope", "x").code()).isEqualTo(2);
            assertThat(site.run("skills", "install", "--dir", "d", "--agent", "claude").code()).isEqualTo(2);
            assertThat(site.run("skills", "install", "nothing", "--agent", "claude").code()).isEqualTo(2);
            assertThat(site.run("skills", "show", "nothing").code()).isEqualTo(2);
            assertThat(site.run("skills", "show", "modbus-cli").code()).isZero();
            assertThat(site.run("skills").code()).isEqualTo(2);
        }
    }

    @Test
    void outputsOfTablesAndDryRuns() throws IOException {
        try (TestSite site = TestSite.start(dir)) {
            assertThat(site.device("write", "hr:1", "2", "--dry-run", "--output", "table").out()).contains("would");
            assertThat(site.device("mask-write", "hr:1", "--set", "2", "--dry-run", "--output", "table").out())
                    .contains("mask-write");
            assertThat(site.device("write", "hr:1", "2", "--multiple", "--yes").code()).isZero();
            assertThat(site.device("write", "coil:0", "1", "--multiple", "--yes").code()).isZero();
            assertThat(site.device("--verbose", "--quiet", "read", "hr:1").code()).isZero();
            assertThat(site.device("--verbose", "read", "hr:1").err()).contains("read unit 1");
            assertThat(site.device("--anomaly-reports", "read", "hr:1").code()).isZero();
            assertThat(site.device("--timeout", "x", "read", "hr:1").code()).isEqualTo(2);
            assertThat(site.device("--retries", "6", "read", "hr:1").code()).isEqualTo(2);
            assertThat(site.device("--retries", "5", "read", "hr:1").code()).isZero();
            assertThat(site.run("--tcp", site.address(), "-u", "900", "read", "hr:1").code()).isEqualTo(2);
            assertThat(site.run("--serial", "none", "read", "hr:1").code()).isEqualTo(3);
            assertThat(site.run("--serial", "none", "doctor").code()).isEqualTo(6);
            assertThat(site.run("--rtu-tcp", site.address(), "--timeout", "100ms", "doctor").code()).isEqualTo(6);
            assertThat(site.run("--serial", "none", "scan", "units", "--units", "0").code()).isEqualTo(2);
        }
    }

    @Test
    void anAuditTrailThatCannotBeWrittenStopsTheWrite() throws IOException {
        try (TestSite site = TestSite.start(dir)) {
            site.file("state", "a file, not a directory");
            assertThat(site.device("write", "hr:1", "2", "--yes").code()).isEqualTo(1);
            assertThat(site.device("read", "hr:1").out()).contains("\"value\": 1");
        }
    }
}
