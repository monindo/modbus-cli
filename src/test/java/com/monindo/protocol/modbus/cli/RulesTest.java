package com.monindo.protocol.modbus.cli;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.monindo.protocol.modbus.cli.config.Durations;
import com.monindo.protocol.modbus.cli.config.SiteProfile;
import com.monindo.protocol.modbus.cli.config.Targets;
import com.monindo.protocol.modbus.cli.output.Csv;
import com.monindo.protocol.modbus.cli.output.LineDiff;
import com.monindo.protocol.modbus.cli.point.Codec;
import com.monindo.protocol.modbus.cli.point.PointCsv;
import com.monindo.protocol.modbus.cli.point.References;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The rules of the parsers, and the gate of the agents. */
class RulesTest {

    @TempDir
    Path dir;

    private static com.monindo.protocol.modbus.points.Point point(String type, String scale, String order) {
        return PointCsv.point(Map.of("name", "p", "address", "hr:0", "type", type, "scale", scale, "order", order));
    }

    @Test
    void valuesGoToRegistersAndBack() {
        for (String type : new String[] {"int16", "uint16", "int32", "uint32", "int64"}) {
            for (String order : new String[] {"abcd", "cdab", "badc", "dcba"}) {
                var p = point(type, "1", order);
                assertThat(Codec.decode(p, Codec.encode(p, "1234"))).as(type + order).hasToString("1234");
            }
        }
        for (String type : new String[] {"float32", "float64"}) {
            var p = point(type, "1", "cdab");
            assertThat(Codec.decode(p, Codec.encode(p, "-2.5"))).hasToString("-2.5");
        }
        var tenth = point("int16", "0.1", "abcd");
        assertThat(Codec.decode(tenth, Codec.encode(tenth, "-3.4"))).hasToString("-3.4");
        assertThatThrownBy(() -> Codec.encode(tenth, "0.05")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Codec.encode(point("int16", "1", "abcd"), "40000"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Codec.encode(point("uint16", "1", "abcd"), "-1"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(Codec.bit("ON")).isTrue();
        assertThat(Codec.bit("0")).isFalse();
    }

    @Test
    void references() {
        assertThat(References.parse("40001")).hasValueSatisfying(r -> assertThat(r.address()).isZero());
        assertThat(References.parse("465536")).isPresent();
        assertThat(References.parse("name")).isEmpty();
        assertThatThrownBy(() -> References.parse("hr:70000")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> References.parse("40000")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void pointMapProblemsNameTheirLine() {
        PointCsv.Result r = PointCsv.read("""
                name,address,type,order,scale,length,unit
                a,hr:0,uint16,,,,
                a,hr:1,uint16,,,,
                b,hr:2,uint99,,,,
                c,hr:3,uint16,xxxx,,,
                d,hr:4,uint16,,abc,,
                e,hr:5,string,,,,
                f,coil:0,uint16,,,,
                g,hr:6,uint16,,,,999
                """);
        assertThat(r.points()).hasSize(1);
        assertThat(r.problems()).hasSize(7).allMatch(p -> p.matches("(?s).*[0-9].*"));
        assertThat(PointCsv.read("nothing,here\n").problems()).isNotEmpty();
        assertThat(PointCsv.read("name,address,\n\"x,hr:0\n").problems()).isNotEmpty();
    }

    @Test
    void csvAndDiffAndDurations() {
        String line = Csv.line(List.of("a,b", "say \"x\"", "=cmd", "plain"));
        assertThat(Csv.parse(line.strip())).hasSize(4).first().isEqualTo("a,b");
        assertThat(LineDiff.diff("a\nb\n", "a\nc\n")).isNotEmpty();
        assertThat(LineDiff.diff("a\n", "a\n")).allMatch(l -> !l.startsWith("-") && !l.startsWith("+"));
        for (String good : new String[] {"100ms", "2s", "3m", "1h", "1d"}) {
            assertThat(Durations.parse(good)).as(good).isPresent()
                    .hasValueSatisfying(d -> assertThat(Durations.format(d)).isNotEmpty());
        }
        assertThat(Durations.parse("2 weeks")).isEmpty();
    }

    @Test
    void csvCellsThatStartAFormulaAreNeutralised() {
        for (String formula : new String[] {"=cmd", "+cmd", "-cmd", "@cmd", "\tcmd", "\rcmd", "=1+1", "-1+cmd"}) {
            assertThat(Csv.parse(Csv.line(List.of(formula)).replace("\r\n", ""))).as(formula)
                    .first().asString().startsWith("'");
        }
        for (String plain : new String[] {"-1", "+2.5", "-1.0E-5", "-Infinity", "a=b", "'=x", ""}) {
            assertThat(Csv.field(plain)).isEqualTo(plain);
        }
    }

    @Test
    void aWrittenPointMapHoldsNoFormula() {
        var points = PointCsv.read("name,address,type,scale,offset,measure\n=cmd,hr:1,int16,-1,-2.5,@unit\n").points();
        assertThat(PointCsv.write(points)).contains("'=cmd", "'@unit", ",-1,-2.5,").doesNotContain(",@unit");
        var longName = PointCsv.read("name,address\n=" + "a".repeat(63) + ",hr:1\n").points();
        assertThatThrownBy(() -> PointCsv.write(longName)).isInstanceOf(CliException.class);
    }

    @Test
    void targets() {
        assertThat(Targets.of(Map.of(), "--")).isEmpty();
        assertThat(Targets.of(Map.of("tcp", "[::1]:1502"), "--")).isPresent();
        assertThat(Targets.of(Map.of("rtu-tcp", "h:4001"), "--")).isPresent();
        assertThat(Targets.of(Map.of("ascii-tcp", "h:4001"), "--")).isPresent();
        assertThat(Targets.of(Map.of("rtu-udp", "h:4001"), "--")).isPresent();
        assertThat(Targets.of(Map.of("serial", "p", "mode", "ascii", "baud", "9600", "parity", "none", "data-bits",
                "8", "stop-bits", "1", "half-duplex", "rts"), "--")).isPresent();
        for (Map<String, String> bad : List.of(Map.of("tcp", "a", "tls", "b"), Map.of("rtu-tcp", "h"),
                Map.of("tcp", "h:99999"), Map.of("serial", "p", "mode", "x"), Map.of("serial", "p", "baud", "x"),
                Map.of("serial", "p", "parity", "x"), Map.of("serial", "p", "half-duplex", "x"),
                Map.of("tcp", "h", "baud", "9600"), Map.of("baud", "9600"))) {
            assertThatThrownBy(() -> Targets.of(bad, "--")).as(bad.toString()).isInstanceOf(CliException.class);
        }
    }

    @Test
    void profiles() throws IOException {
        Files.writeString(dir.resolve("m.csv"), "name,address\nx,hr:9\n");
        SiteProfile p = SiteProfile.parse("s", """
                target: {tcp: host}
                unit: 4
                read-only: false
                timeouts: {request: 2s, retries: 2}
                points:
                  - {name: a, address: "hr:0"}
                points-file: m.csv
                mcp:
                  writable:
                    - {point: a, min: 1, max: 5}
                """, dir.resolve("s.yaml").toString());
        assertThat(p.points()).hasSize(2);
        assertThat(p.agentWrites()).hasSize(1);
        for (String bad : new String[] {"colour: red", "unit: 300", "target: {colour: a}", "timeouts: {request: 1ms}",
            "points: [{colour: a}]", "points: [{name: a, address: zz}]",
            "points: [{name: a, address: \"hr:0\"}, {name: a, address: \"hr:1\"}]", "points-file: none.csv",
            "mcp: {writable: [{min: 1}]}", "mcp: {writable: [{point: a, min: x}]}", "tls: {certificate: a}",
            "- a"}) {
            assertThatThrownBy(() -> SiteProfile.parse("s", bad, dir.resolve("s.yaml").toString())).as(bad)
                    .isInstanceOf(CliException.class);
        }
    }

    @Test
    void anAgentWritesOnlyWhatTheSiteLists() throws IOException {
        try (TestSite site = TestSite.start(dir)) {
            site.file("config/sites/s.yaml", """
                    target: {tcp: "%s"}
                    unit: 1
                    points:
                      - {name: level, address: "hr:1"}
                      - {name: other, address: "hr:2"}
                    mcp:
                      writable:
                        - {point: level, min: 1, max: 5}
                    """.formatted(site.address()));
            Host agent = site.host().forAgent("mcp", question -> java.util.Optional.of(true));
            assertThat(CliRun.of(agent, "--site", "s", "write", "level", "3").code()).isZero();
            assertThat(CliRun.of(agent, "--site", "s", "write", "level", "9").err()).contains("outside");
            assertThat(CliRun.of(agent, "--site", "s", "write", "other", "1").err()).contains("writable");
            assertThat(CliRun.of(agent, "--site", "s", "write", "hr:1", "1").code()).isEqualTo(5);
            assertThat(CliRun.of(agent, "--site", "s", "-u", "2", "write", "level", "3").code()).isEqualTo(5);
            assertThat(CliRun.of(agent, "--site", "s", "mask-write", "level", "--set", "1").code()).isEqualTo(5);
            assertThat(CliRun.of(agent, "--site", "s", "--tcp", "192.0.2.1", "write", "level",
                    "3").code()).isEqualTo(5);
            assertThat(CliRun.of(agent, "--site", "s", "--tcp", site.address(), "write", "level", "3").err())
                    .contains("only to the target");
            assertThat(CliRun.of(agent, "write", "hr:1", "1").err()).contains("no target");
        }
    }
}
