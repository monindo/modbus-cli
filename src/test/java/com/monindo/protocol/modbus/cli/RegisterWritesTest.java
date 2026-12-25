package com.monindo.protocol.modbus.cli;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The writes to a device that has only function 06 or only function 16. */
class RegisterWritesTest {

    private static final String MULTIPLE = "--register-writes=multiple";
    private static final String SINGLE = "--register-writes=single";

    @TempDir
    Path dir;

    private TestSite site;

    @BeforeEach
    void start() throws IOException {
        site = TestSite.start(dir);
    }

    @AfterEach
    void stop() {
        site.close();
    }

    private CliRun expect(int code, String... args) {
        CliRun run = site.device(args);
        assertThat(run.code()).as(run.err() + run.out()).isEqualTo(code);
        return run;
    }

    private void checkoutPlan() throws IOException {
        site.file("plan.yaml", "points: [{name: a, command: {point: \"hr:1\", value: 50}, expect: {value: 50}}]");
    }

    @Test
    void aDeviceWithFunction16Only() throws IOException {
        checkoutPlan();
        site.absent.add(6);
        expect(0, "snapshot", "--range", "hr:0-2", "--file", "before.json");
        CliRun refused = expect(4, "write", "hr:1", "2", "--yes");
        assertThat(refused.err()).contains("function 6", "--register-writes");
        assertThat(site.writes).containsExactly(6);
        site.writes.clear();
        expect(0, MULTIPLE, "write", "hr:1", "2", "--yes");
        expect(0, MULTIPLE, "undo", "--yes");
        assertThat(expect(0, "read", "hr:1").out()).contains("\"value\": 1");
        expect(0, MULTIPLE, "write", "hr:1", "3", "--yes");
        expect(0, MULTIPLE, "restore", "before.json", "--yes");
        assertThat(expect(0, "read", "hr:1").out()).contains("\"value\": 1");
        expect(0, MULTIPLE, "checkout", "plan.yaml", "--yes");
        assertThat(site.writes).hasSize(6).containsOnly(16);
        site.writes.clear();
        // The setting is for registers: a coil keeps function 05.
        expect(0, MULTIPLE, "write", "coil:0", "1", "--yes");
        assertThat(site.writes).containsExactly(5);
    }

    @Test
    void aDeviceWithFunction06Only() throws IOException {
        checkoutPlan();
        site.absent.add(16);
        assertThat(expect(4, "write", "hr:1", "2", "3", "--yes").err()).contains("function 16", "--register-writes");
        assertThat(site.writes).containsExactly(16);
        site.writes.clear();
        for (String[] args : new String[][] {{"hr:1", "2", "3"}, {"hr:1", "2", "--type=float32"},
                {"hr:1", "2", "--multiple"}}) {
            String[] all = new String[args.length + 3];
            all[0] = SINGLE;
            all[1] = "write";
            System.arraycopy(args, 0, all, 2, args.length);
            all[all.length - 1] = "--yes";
            assertThat(expect(2, all).err()).contains("needs function 16", "Nothing was sent");
            all[all.length - 1] = "--dry-run";
            expect(2, all);
        }
        assertThat(site.writes).isEmpty();
        expect(0, SINGLE, "write", "hr:1", "2", "--yes");
        expect(0, SINGLE, "undo", "--yes");
        expect(0, SINGLE, "checkout", "plan.yaml", "--yes");
        assertThat(site.writes).containsExactly(6, 6, 6, 6);
        site.file("long.yaml", "points: [{name: a, command: {point: \"hr:1\", value: 50}, expect: {value: 50}},"
                + "{name: b, command: {point: long, value: 5}, expect: {value: 5}}]");
        site.file("config/sites/plant.yaml", "points: [{name: long, address: \"hr:1\", type: int32}]");
        site.writes.clear();
        expect(2, "--site", "plant", SINGLE, "checkout", "long.yaml", "--yes");
        assertThat(site.writes).isEmpty();
    }

    /** The session wrote two registers with function 16; a device with function 06 only cannot take them back. */
    @Test
    void undoAndRestoreNeverCutAValue() throws IOException {
        expect(0, "snapshot", "--range", "hr:0-2", "--file", "range.json");
        site.file("config/sites/one.yaml", "points: [{name: g, address: \"hr:1\"}, {name: h, address: \"hr:2\"}]");
        expect(0, "--site", "one", "snapshot", "--file", "one.json");
        site.file("config/sites/long.yaml", "points: [{name: g, address: \"hr:1\"},"
                + "{name: long, address: \"hr:1\", type: int32}]");
        expect(0, "--site", "long", "snapshot", "--file", "long.json");
        expect(0, "write", "hr:1", "8", "9", "--yes");
        site.writes.clear();
        assertThat(expect(2, SINGLE, "undo", "--yes").err()).contains("hr:1", "2 registers");
        // Nobody knows what the registers of a range hold, and here they are one value.
        assertThat(expect(2, SINGLE, "restore", "range.json", "--yes").err()).contains("2 registers");
        expect(2, SINGLE, "restore", "long.json", "--yes");
        assertThat(site.writes).isEmpty();
        // Each register is a point of its own.
        expect(0, SINGLE, "restore", "one.json", "--yes");
        assertThat(site.writes).containsExactly(6, 6);
        assertThat(expect(0, "diff", "one.json", "--live").code()).isZero();
        // Without the setting, one write as before.
        expect(0, "write", "hr:1", "8", "9", "--yes");
        site.writes.clear();
        expect(0, "restore", "one.json", "--yes");
        assertThat(site.writes).containsExactly(16);
    }

    @Test
    void theOptionWinsOverTheProfile() throws IOException {
        for (String value : new String[] {"both", "single", "multiple"}) {
            CliRun add = site.device("--register-writes", value, "site", "add", "plant", "--force");
            assertThat(add.code()).as(add.err()).isZero();
            assertThat(site.run("site", "show", "plant").out()).contains("\"registerWrites\": \"" + value + "\"");
            assertThat(Files.readString(dir.resolve("config/sites/plant.yaml"))).contains("register-writes: " + value);
        }
        assertThat(site.run("--site", "plant", "write", "hr:1", "2", "--yes").code()).isZero();
        assertThat(site.run("--site", "plant", "--register-writes", "both", "write", "hr:1", "3", "--yes").code())
                .isZero();
        assertThat(site.writes).containsExactly(16, 6);
        assertThat(expect(2, "--register-writes", "x", "write", "hr:1", "2", "--yes").err())
                .contains("--register-writes: both, single or multiple");
        assertThat(expect(2, "--register-writes", "x", "site", "add", "other").err()).contains("both, single");
        site.file("config/sites/bad.yaml", "register-writes: 16\n");
        assertThat(site.run("site", "show", "bad").err()).contains("register-writes: both, single or multiple");
    }
}
