package com.monindo.protocol.modbus.cli;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.ServerSocket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Site profiles, point maps and the agent skills. */
class SiteAndMapTest {

    private static final String MAP = """
            name,unit,address,type,length,order,scale,offset,measure
            level,1,hr:0,int16,,,0.1,,m
            pump,1,coil:0,bool,,,,,
            count,1,ir:0,uint16,,,,,
            """;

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

    private CliRun ok(String... args) {
        CliRun run = site.run(args);
        assertThat(run.code()).as(run.err() + run.out()).isZero();
        return run;
    }

    @Test
    void aSiteGivesTheTargetAndThePoints() throws IOException {
        site.file("map.csv", MAP);
        ok("--tcp", site.address(), "--unit", "1", "--timeout", "2s", "--retries", "1", "site", "add", "plant");
        ok("site", "use", "plant");
        assertThat(ok("site", "list", "--output", "table").out()).contains("plant", "yes");
        assertThat(ok("map", "import", "map.csv").out()).contains("\"points\": 3");
        CliRun read = ok("read", "--output", "table");
        assertThat(read.out()).contains("level", "20", "pump", "off", "count", "7");
        ok("write", "level", "12.5", "--yes");
        assertThat(ok("read", "level").out()).contains("12.5");
        assertThat(ok("map", "export").out()).contains("level,1,hr:0,int16");
        ok("map", "export", "--file", "out.csv");
        assertThat(site.run("map", "export", "--file", "out.csv").code()).isEqualTo(5);
        assertThat(site.run("read", "level", "--type", "uint16").code()).isEqualTo(2);
        assertThat(site.run("read", "level", "--count", "2").code()).isEqualTo(2);
        Map<String, Object> shown = TestSite.json(ok("site", "show"));
        assertThat(shown.get("points")).hasToString("3");
        assertThat(ok("site", "show", "--output", "table").out()).contains("target");
        assertThat(ok("__complete", "points").out().lines()).contains("level", "pump");
        assertThat(ok("__complete", "sites").out()).contains("plant");
        assertThat(ok("__complete", "other").out()).isEmpty();
        ok("site", "remove", "plant");
        assertThat(site.run("site", "show").code()).isEqualTo(2);
    }

    /** The digits of such a number do not fit in the memory: the file of the site is refused. */
    @Test
    void aWriteLimitOfASiteWithAHugeExponentIsAUsageError() throws IOException {
        for (String limit : List.of("max: 1e999999999", "min: -1e-999999999", "max: " + "9".repeat(65))) {
            site.file("config/sites/plant.yaml", """
                    target: {tcp: "%s"}
                    unit: 1
                    points:
                      - {name: setpoint, address: "hr:1"}
                    mcp:
                      writable:
                        - {point: setpoint, %s}
                    """.formatted(site.address(), limit));
            CliRun run = site.run("site", "show", "plant");
            assertThat(run.code()).as(limit).isEqualTo(2);
            assertThat(run.err()).as(limit).contains("plant.yaml", "the ").doesNotContain("OutOfMemory");
        }
    }

    @Test
    void aReadOnlySiteCannotBeChanged() {
        ok("--tcp", site.address(), "--read-only", "site", "add", "safe");
        assertThat(site.run("--site", "safe", "write", "hr:1", "2", "--yes").code()).isEqualTo(5);
        assertThat(site.run("site", "remove", "safe").code()).isEqualTo(5);
        assertThat(site.run("--tcp", "192.0.2.1", "site", "add", "safe", "--force").code()).isEqualTo(5);
    }

    @Test
    void siteAddChecks() {
        ok("site", "add", "empty");
        assertThat(site.run("site", "add", "empty").code()).isEqualTo(2);
        ok("--serial", "/dev/ttyUSB9", "--baud", "9600", "site", "add", "empty", "--force");
        assertThat(ok("site", "show", "empty").out()).contains("/dev/ttyUSB9");
        assertThat(site.run("site", "add", "../x").code()).isEqualTo(2);
        assertThat(site.run("--tcp", "a", "--serial", "b", "site", "add", "two").code()).isEqualTo(2);
        assertThat(site.run("site").code()).isEqualTo(2);
        assertThat(site.run("site", "remove", "none").code()).isEqualTo(2);
    }

    @Test
    void mapCheckAndDiff() throws IOException {
        site.file("a.csv", MAP);
        site.file("b.csv", MAP.replace("count,1,ir:0", "count,1,ir:1") + "extra,1,hr:4,uint16,,,,,\n");
        site.file("bad.csv", "name,address\nx,zz\n");
        site.file("overlap.csv", "name,address,type\nx,hr:0,uint32\ny,hr:1,uint16\n");
        ok("map", "check", "a.csv");
        assertThat(site.run("map", "check", "bad.csv", "--output", "table").code()).isEqualTo(6);
        assertThat(site.run("map", "check", "overlap.csv").out()).contains("share items");
        assertThat(site.run("map", "check", "missing.csv").code()).isEqualTo(2);
        assertThat(ok("map", "diff", "a.csv", "b.csv").out()).contains("extra", "count");
        assertThat(ok("map", "diff", "b.csv", "a.csv", "--output", "table").out()).contains("removed");
        assertThat(site.run("map", "diff", "a.csv", "bad.csv").code()).isEqualTo(2);
        assertThat(site.run("map", "import", "a.csv").code()).isEqualTo(2);
        assertThat(site.run("map", "export").code()).isEqualTo(2);
        assertThat(site.run("map").code()).isEqualTo(2);
        ok("site", "add", "s");
        assertThat(site.run("--site", "s", "map", "import", "bad.csv").code()).isEqualTo(2);
    }

    @Test
    void skillsInstallAndRemove() throws IOException {
        assertThat(ok("skills", "list", "--output", "table").out()).contains("modbus-cli", "modbus-map");
        assertThat(ok("skills", "show", "modbus-cli").out()).contains("Safety rules");
        ok("skills", "install", "--dir", "agent");
        assertThat(Files.exists(dir.resolve("agent/modbus-cli/SKILL.md"))).isTrue();
        ok("skills", "update", "--dir", "agent");
        ok("skills", "remove", "--dir", "agent");
        assertThat(Files.exists(dir.resolve("agent/modbus-cli/SKILL.md"))).isFalse();
    }

    @Test
    void completionScripts() {
        for (String shell : new String[] {"bash", "zsh", "fish", "powershell"}) {
            assertThat(ok("completion", shell).out()).contains("modbus");
        }
    }

    @Test
    void helpAndVersion() {
        assertThat(ok("--help").out()).contains("read", "write", "sim");
        assertThat(ok("version", "--output", "table").out()).contains("modbus-common");
        assertThat(site.run("nothing").code()).isEqualTo(2);
        assertThat(site.run().code()).isEqualTo(2);
    }

    /** One bit of a register and a whole register as a bool can be read. They are not written or served. */
    @Test
    void aMapNamesTheBitsOfARegister() throws IOException {
        site.file("map.csv", """
                name,unit,address,type,bit
                low,1,hr:1,bool,0
                high,1,hr:1,,9
                any,1,hr:1,bool,
                big,1,hr:10,uint64,
                """);
        ok("--tcp", site.address(), "--unit", "1", "--timeout", "2s", "site", "add", "plant");
        ok("site", "use", "plant");
        ok("map", "import", "map.csv");
        ok("write", "hr:1", "512", "--yes");
        ok("write", "hr:10", "18446744073709551615", "--type", "uint64", "--yes");
        assertThat(ok("read", "--output", "csv").out().lines().skip(1).map(line -> line.split(",")[4]))
                .containsExactly("off", "on", "on", "18446744073709551615");
        assertThat(ok("map", "export").out()).contains("name,unit,address,type,length,order,scale,offset,measure,bit",
                "high,1,hr:1,bool,");
        CliRun refused = site.run("write", "high", "0", "--yes");
        assertThat(refused.code()).isEqualTo(2);
        assertThat(refused.err()).contains("mask-write");
        ok("snapshot", "--to", "s.json");
        assertThat(Files.readString(dir.resolve("s.json"))).contains("\"bit\": 9");
        int free;
        try (ServerSocket socket = new ServerSocket(0)) {
            free = socket.getLocalPort();
        }
        ok("--site", "plant", "sim", "--map", "--listen", "127.0.0.1:" + free, "--duration", "200ms");
        for (String line : new String[] {"low,hr:1,int16,2", "low,hr:1,bool,16", "low,coil:3,bool,1"}) {
            site.file("bad.csv", "name,address,type,bit\n" + line + "\n");
            assertThat(site.run("map", "check", "bad.csv").code()).as(line).isNotZero();
        }
        for (String point : new String[] {"{name: a, address: \"hr:0\", bit: 2, value: 1}",
            "{name: a, address: \"hr:0\", type: bool, value: 1}"}) {
            site.file("c.yaml", "points:\n  - " + point + "\n");
            for (String[] args : new String[][] {{"serve", "c.yaml", "--check"},
                {"sim", "--file", "c.yaml"}}) {
                CliRun run = site.run(args);
                assertThat(run.code()).as(run.err()).isEqualTo(2);
                assertThat(run.err()).contains("whole register as uint16");
            }
        }
    }
}
