package com.monindo.protocol.modbus.cli;

import static org.assertj.core.api.Assertions.assertThat;

import com.monindo.protocol.modbus.CoilValues;
import com.monindo.protocol.modbus.DataBytes;
import com.monindo.protocol.modbus.FileRecord;
import com.monindo.protocol.modbus.FileReference;
import com.monindo.protocol.modbus.RegisterValues;
import com.monindo.protocol.modbus.UnitId;
import com.monindo.protocol.modbus.serial.SerialMode;
import com.monindo.protocol.modbus.server.ConnectionPolicy;
import com.monindo.protocol.modbus.server.ModbusDataModel;
import com.monindo.protocol.modbus.server.ModbusServer;
import com.monindo.protocol.modbus.server.RequestContext;
import com.monindo.protocol.modbus.server.RequestPolicy;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The serial line functions, files and the FIFO queue; and snapshots of a point map. */
class LineFunctionsTest {

    @TempDir
    Path dir;

    static final class Device implements ModbusDataModel {
        private int[] file = {1, 2, 3, 4};

        @Override
        public CoilValues readCoils(RequestContext c, int address, int quantity) {
            return CoilValues.of(new boolean[quantity]);
        }

        @Override
        public CoilValues readDiscreteInputs(RequestContext c, int address, int quantity) {
            return CoilValues.of(new boolean[quantity]);
        }

        @Override
        public RegisterValues readHoldingRegisters(RequestContext c, int address, int quantity) {
            return RegisterValues.of(new int[quantity]);
        }

        @Override
        public RegisterValues readInputRegisters(RequestContext c, int address, int quantity) {
            return RegisterValues.of(new int[quantity]);
        }

        @Override
        public void writeCoils(RequestContext c, int address, CoilValues values) {
            // not used
        }

        @Override
        public void writeRegisters(RequestContext c, int address, RegisterValues values) {
            // not used
        }

        @Override
        public RegisterValues readFifoQueue(RequestContext c, int address) {
            return RegisterValues.of(5, 6);
        }

        @Override
        public synchronized List<RegisterValues> readFileRecords(RequestContext c, List<FileReference> references) {
            return references.stream().map(r -> RegisterValues.of(java.util.Arrays.copyOfRange(file, r.record(),
                    r.record() + r.length()))).toList();
        }

        @Override
        public synchronized void writeFileRecords(RequestContext c, List<FileRecord> records) {
            records.forEach(r -> System.arraycopy(r.data().toArray(), 0, file, r.record(), r.data().size()));
        }

        @Override
        public int exceptionStatus(RequestContext c) {
            return 3;
        }

        @Override
        public DataBytes serverId(RequestContext c) {
            return DataBytes.of((byte) 1, (byte) 0xFF);
        }
    }

    @Test
    void theLineFunctionsFilesAndTheQueue() throws IOException {
        try (ModbusServer server = ModbusServer
                .tcp(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), new Device())
                .serialFramesOverTcp(SerialMode.RTU).serialLineFunctions(true).units(new UnitId(1))
                .connections(ConnectionPolicy.allowAll()).writes(RequestPolicy.allowAll())
                .diagnosticControl(RequestPolicy.allowAll()).build();
                TestSite site = TestSite.start(dir)) {
            server.start();
            String target = "127.0.0.1:" + server.port();
            String[] base = {"--rtu-tcp", target, "--unit", "1"};
            java.util.function.BiFunction<Integer, String, String> run = (code, line) -> {
                String[] args = java.util.stream.Stream.concat(java.util.Arrays.stream(base),
                        java.util.Arrays.stream(line.split(" "))).toArray(String[]::new);
                CliRun r = site.run(args);
                assertThat(r.code()).as(line + "\n" + r.out() + r.err()).isEqualTo(code);
                return r.out();
            };
            assertThat(run.apply(0, "diag echo -o json")).contains("\"echo\": true");
            assertThat(run.apply(0, "diag counters -o table")).contains("busMessage");
            assertThat(run.apply(0, "diag status -o json")).contains("\"exceptionStatus\": 3");
            assertThat(run.apply(0, "diag control --action clear-counters --yes -o table")).contains("done:");
            assertThat(run.apply(0, "diag control --action clear-overrun --yes")).contains("diagnostics");
            assertThat(run.apply(0, "file get 4 1 2 -o json")).contains("\"items\"", "2", "3");
            assertThat(run.apply(0, "file put 4 1 9 8 --yes")).contains("write-file");
            assertThat(run.apply(0, "file get 4 1 2 -o table")).contains("9", "8");
            assertThat(run.apply(0, "fifo 0 -o json")).contains("\"items\"", "5");
            assertThat(run.apply(0, "fifo 0 -o table")).contains("POSITION");
            run.apply(2, "fifo 70000");
            assertThat(run.apply(0, "probe -o table")).contains("report-server-id");
        }
    }

    @Test
    void aSnapshotOfTheMapClonesADevice() throws IOException {
        try (TestSite site = TestSite.start(dir)) {
            site.file("map.csv", "name,address,type,scale,measure\nlevel,hr:0,int16,0.1,%\nrelay,coil:0,bool,,\n");
            assertThat(site.run("--tcp", site.address(), "--unit", "1", "site", "add", "plant").code()).isZero();
            assertThat(site.run("--site", "plant", "map", "import", "map.csv").code()).isZero();
            String file = dir.resolve("snap.json").toString();
            CliRun snap = site.run("--site", "plant", "snapshot", "--to", file);
            assertThat(snap.code()).as(snap.err()).isZero();
            assertThat(Files.readString(dir.resolve("snap.json"))).contains("\"name\": \"level\"", "modbus-snapshot/1");
            assertThat(site.run("--site", "plant", "diff", file, file).out()).contains("\"same\": true");
            CliRun sim = site.run("sim", "--from", file, "--listen", "127.0.0.1:" + freePort(), "--duration", "200ms");
            assertThat(sim.code()).as(sim.err()).isZero();
            assertThat(sim.out()).contains("simulating 2 points");
            assertThat(site.run("sim", "--from", file, "--map").code()).isEqualTo(2);
        }
    }

    private static int freePort() throws IOException {
        try (var s = new java.net.ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            return s.getLocalPort();
        }
    }
}
