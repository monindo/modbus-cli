package com.monindo.protocol.modbus.cli;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The commands against a loopback device. */
class CommandTest {

    @TempDir
    Path dir;

    TestSite site;

    @BeforeEach
    void start() throws IOException {
        site = TestSite.start(dir);
    }

    @AfterEach
    void stop() {
        site.close();
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> list(CliRun run, String key) {
        return (List<Map<String, Object>>) TestSite.json(run).get(key);
    }

    private Object value(String... args) {
        CliRun run = site.device(args);
        assertThat(run.code()).as(run.err()).isZero();
        return list(run, "values").get(0).get("value");
    }

    @Test
    void readDecodesEachTable() {
        CliRun run = site.device("read", "ir:0", "di:0", "coil:0", "hr:0");
        assertThat(run.code()).as(run.err()).isZero();
        assertThat(TestSite.json(run)).containsEntry("schema", "modbus-cli/read/1");
        assertThat(list(run, "values")).extracting(v -> String.valueOf(v.get("value")))
                .containsExactly("7", "true", "false", "200");
        assertThat(String.valueOf(value("read", "ir:1", "--type", "int16", "--scale", "0.1"))).isEqualTo("-1.5");
        assertThat(String.valueOf(value("read", "30011", "--type", "float32"))).isEqualTo("2.5");
        assertThat(value("read", "hr:10", "--type", "string", "--length", "4")).isEqualTo("ab");
    }

    @Test
    void readCountAndFormats() {
        CliRun table = site.device("read", "hr:0", "--count", "3", "--output", "table");
        assertThat(table.out()).contains("hr:0", "hr:1", "hr:2", "200");
        CliRun csv = site.device("read", "ir:0", "--output", "csv");
        assertThat(csv.out()).startsWith("point,unit,table,address,value").contains("ir:0,1,ir,0,7");
    }

    @Test
    void aBadAddressDoesNotHideTheOthers() {
        CliRun run = site.device("read", "hr:0", "hr:3", "--output", "table");
        assertThat(run.code()).isEqualTo(6);
        assertThat(run.out()).contains("200", "Exception 2");
        assertThat(site.device("read", "hr:300").code()).isEqualTo(4);
    }

    @Test
    void usageErrors() {
        assertThat(site.device("read").code()).isEqualTo(2);
        assertThat(site.device("read", "nothing").code()).isEqualTo(2);
        assertThat(site.device("read", "hr:0", "--count", "0").code()).isEqualTo(2);
        assertThat(site.device("read", "hr:0", "--output", "md").code()).isEqualTo(2);
        assertThat(site.run("read", "hr:0").err()).contains("no target");
        assertThat(site.run("--tcp", "127.0.0.1", "--serial", "x", "read", "hr:0").code()).isEqualTo(2);
    }

    @Test
    void noAnswerHasExitCode3() {
        assertThat(site.run("--tcp", "127.0.0.1:1", "read", "hr:0").code()).isEqualTo(3);
        assertThat(site.run("--tcp", "127.0.0.1:1", "ping", "--count", "1").code()).isEqualTo(3);
    }

    @Test
    void writeNeedsAConfirmation() {
        CliRun refused = site.device("write", "hr:0", "21");
        assertThat(refused.code()).isEqualTo(5);
        assertThat(String.valueOf(value("read", "hr:0"))).isEqualTo("200");

        site.answer = Optional.of(false);
        assertThat(site.device("write", "hr:1", "5").code()).isEqualTo(5);
        site.answer = Optional.of(true);
        assertThat(site.device("write", "hr:1", "5").code()).isZero();
        assertThat(site.questions).last().asString().contains("write 5 to hr:1", "items before: [1]");
        assertThat(String.valueOf(value("read", "hr:1"))).isEqualTo("5");
    }

    @Test
    void dryRunSendsNothing() throws IOException {
        CliRun run = site.device("write", "coil:0", "on", "--dry-run");
        assertThat(run.code()).as(run.err()).isZero();
        assertThat(TestSite.json(run)).containsEntry("dryRun", true);
        assertThat(value("read", "coil:0")).isEqualTo(false);
        assertThat(Files.exists(dir.resolve("state/audit.jsonl"))).isFalse();
    }

    @Test
    void writesAreAuditedWithTheValueBefore() throws IOException {
        assertThat(site.device("write", "coil:0", "on", "--yes").code()).isZero();
        assertThat(site.device("write", "hr:1", "3", "4", "--yes").code()).isZero();
        assertThat(site.device("write", "hr:0", "--type", "int16", "--scale", "0.1", "--yes", "--", "-2.5").code())
                .isZero();
        assertThat(value("read", "coil:0")).isEqualTo(true);
        assertThat(String.valueOf(value("read", "hr:2"))).isEqualTo("4");
        List<String> audit = Files.readAllLines(auditFile());
        assertThat(audit).hasSize(3);
        assertThat(audit.get(0)).contains("modbus-cli/audit/1", "\"before\":[0]", "\"sent\":[1]");
    }

    private Path auditFile() throws IOException {
        try (var files = Files.walk(dir.resolve("state"))) {
            return files.filter(Files::isRegularFile).findFirst().orElseThrow();
        }
    }

    @Test
    void aRefusedWriteIsAuditedAndHasExitCode4() throws IOException {
        CliRun run = site.device("write", "hr:5", "1", "--yes");
        assertThat(run.code()).isEqualTo(4);
        assertThat(Files.readString(auditFile())).contains("exception:2");
    }

    @Test
    void readOnlyRefuses() {
        CliRun run = site.device("--read-only", "write", "hr:1", "2", "--yes");
        assertThat(run.code()).isEqualTo(5);
        assertThat(run.err()).contains("read-only");
    }

    @Test
    void writeChecksItsArguments() {
        assertThat(site.device("write", "ir:0", "1", "--yes").code()).isEqualTo(2);
        assertThat(site.device("write", "hr:0", "abc", "--yes").code()).isEqualTo(2);
        assertThat(site.device("write", "hr:0", "70000", "--yes").code()).isEqualTo(2);
        assertThat(site.device("write", "coil:0", "maybe", "--yes").code()).isEqualTo(2);
    }

    @Test
    void maskWrite() {
        assertThat(site.device("mask-write", "hr:1", "--set", "4,5", "--clear", "0", "--yes").code()).isZero();
        assertThat(String.valueOf(value("read", "hr:1"))).isEqualTo("48");
        assertThat(site.device("mask-write", "hr:1", "--and", "0x000F", "--or", "0x0100", "--yes").code()).isZero();
        assertThat(String.valueOf(value("read", "hr:1"))).isEqualTo("256");
        assertThat(site.device("mask-write", "hr:1", "--set", "16", "--yes").code()).isEqualTo(2);
        assertThat(site.device("mask-write", "hr:1", "--yes").code()).isEqualTo(2);
        assertThat(site.device("mask-write", "hr:1", "--set", "1", "--clear", "1").code()).isEqualTo(2);
        assertThat(site.device("mask-write", "hr:1", "--set", "1", "--and", "1").code()).isEqualTo(2);
        assertThat(site.device("mask-write", "coil:0", "--set", "1").code()).isEqualTo(2);
    }

    @Test
    void dumpReadsAroundHoles() {
        CliRun run = site.device("dump", "hr", "--count", "20");
        assertThat(run.code()).isEqualTo(6);
        assertThat((List<?>) TestSite.json(run).get("items")).hasSize(8);
        assertThat(list(run, "errors")).extracting(e -> String.valueOf(e.get("address")))
                .containsExactly("3", "6", "14");
        assertThat(site.device("dump", "ir", "--count", "2", "--output", "table").out()).contains("0x0007");
        assertThat(site.device("dump", "coil", "--count", "1", "--output", "csv").out()).contains("coil,0,0");
        assertThat(site.device("dump", "xx").code()).isEqualTo(2);
        assertThat(site.device("dump", "hr", "--from", "65535", "--count", "2").code()).isEqualTo(2);
    }

    @Test
    void identifyPingDoctor() {
        CliRun identify = site.device("identify");
        assertThat(identify.code()).as(identify.err()).isZero();
        assertThat(identify.out()).contains("ACME", "P1");
        assertThat(site.device("identify", "--output", "table").out()).contains("vendorName");
        CliRun ping = site.device("ping", "--count", "2");
        assertThat(TestSite.json(ping).get("answered")).hasToString("2");
        assertThat(site.device("ping", "--count", "1", "--output", "table").out()).contains("unit 1: ok in");
        assertThat(site.device("ping", "--count", "0").code()).isEqualTo(2);
        CliRun doctor = site.device("doctor", "--output", "table");
        assertThat(doctor.code()).isZero();
        assertThat(doctor.out()).contains("connection", "unit 1 answers");
        assertThat(site.run("--tcp", "127.0.0.1:1", "doctor").code()).isEqualTo(6);
        assertThat(site.run("doctor").code()).isEqualTo(6);
    }

    @Test
    void scans() {
        CliRun units = site.device("scan", "units", "--units", "1-3", "--pause", "0ms");
        assertThat(units.code()).as(units.err()).isZero();
        assertThat(list(units, "units")).extracting(u -> String.valueOf(u.get("unit"))).containsExactly("1", "2");
        assertThat(site.device("scan", "units", "--units", "3").code()).isEqualTo(3);
        CliRun addresses = site.device("scan", "addresses", "--table", "hr", "--to", "20", "--pause", "0ms",
                "--output", "table");
        assertThat(addresses.code()).isZero();
        assertThat(addresses.out().lines().skip(1)).extracting(l -> l.replaceAll("\\s+", " ").strip())
                .containsExactly("hr 0 2 3", "hr 5 5 1", "hr 10 13 4");
        assertThat(list(site.device("scan", "addresses", "--to", "1", "--pause", "0ms"), "ranges")).isNotEmpty();
        assertThat(site.device("scan", "addresses", "--from", "2", "--to", "1").code()).isEqualTo(2);
        assertThat(site.device("scan", "units", "--units", "9-1").code()).isEqualTo(2);
        assertThat(site.device("scan").code()).isEqualTo(2);
    }

    @Test
    void watch() {
        CliRun run = site.device("watch", "ir:0", "ir:1", "--poll", "100ms", "--duration", "300ms");
        assertThat(run.code()).as(run.err()).isZero();
        assertThat(run.out().lines()).hasSize(2).allMatch(l -> l.contains("modbus-cli/watch/1"));
        assertThat(site.device("watch", "ir:0", "--changes", "1", "--output", "csv").out())
                .startsWith("time,point").contains("2026-01-02T03:04:05Z,ir:0,1,0,7");
        assertThat(site.device("watch", "ir:0", "--changes", "1", "--output", "table").out()).contains("ir:0  7");
        assertThat(site.device("watch", "ir:0", "--poll", "1ms").code()).isEqualTo(2);
        assertThat(site.device("watch", "ir:0", "--changes", "0").code()).isEqualTo(2);
        assertThat(site.device("watch", "ir:0", "--duration", "x").code()).isEqualTo(2);
    }
}
