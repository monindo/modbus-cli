package com.monindo.protocol.modbus.cli;

import com.monindo.protocol.modbus.UnitId;
import com.monindo.protocol.modbus.cli.config.Target;
import com.monindo.protocol.modbus.cli.json.JsonException;
import com.monindo.protocol.modbus.cli.json.JsonReader;
import com.monindo.protocol.modbus.cli.safety.Confirmer;
import com.monindo.protocol.modbus.cli.serve.ServerAccess;
import com.monindo.protocol.modbus.cli.sim.Simulation;
import com.monindo.protocol.modbus.serial.SerialChannel;
import com.monindo.protocol.modbus.server.ConnectionPolicy;
import com.monindo.protocol.modbus.server.ModbusServer;
import com.monindo.protocol.modbus.server.RequestPolicy;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

/** A temporary configuration directory and a loopback device, for the tests of the commands. */
public final class TestSite implements AutoCloseable {

    /** The device: fixed values, so that the tests can compare them. */
    public static final String DEVICE = """
            identification: {vendor: ACME, product: P1, revision: "2"}
            points:
              - {name: a, address: "ir:0", type: uint16, value: 7}
              - {name: b, address: "ir:1", type: int16, scale: 0.1, value: -1.5}
              - {name: c, address: "ir:10", type: float32, value: 2.5}
              - {name: d, address: "di:0", value: true}
              - {name: e, address: "coil:0", value: false, writable: true}
              - {name: f, address: "hr:0", type: int16, scale: 0.1, value: 20, writable: true}
              - {name: g, address: "hr:1", type: uint16, value: 1, writable: true}
              - {name: h, address: "hr:2", type: uint16, value: 0, writable: true}
              - {name: ro, address: "hr:5", type: uint16, value: 9}
              - {name: s, address: "hr:10", type: string, length: 4, value: ab, writable: true}
            """;

    /** A clock that does not move. */
    public static final Clock CLOCK = Clock.fixed(Instant.parse("2026-01-02T03:04:05Z"), ZoneOffset.UTC);

    private final Path dir;
    private final ModbusServer server;
    private final AtomicInteger events;
    /** The questions that the confirmer got. */
    public final List<String> questions = new ArrayList<>();
    /** The answer of the person at the terminal; empty when no terminal can ask. */
    public Optional<Boolean> answer = Optional.empty();

    /** The clock of the hosts. */
    public Clock clock = CLOCK;

    /** The functions of the writes that the device got, in order, also those that it refused. */
    public final List<Integer> writes;
    /** The write functions that the device does not have: it answers exception 1. */
    public final Set<Integer> absent;

    private TestSite(Path dir, ModbusServer server, List<Integer> writes, Set<Integer> absent,
            AtomicInteger events) {
        this.writes = writes;
        this.events = events;
        this.absent = absent;
        this.dir = dir;
        this.server = server;
    }

    /** A device that accepts writes, and empty directories under {@code dir}. */
    public static TestSite start(Path dir) throws IOException {
        List<Integer> writes = new CopyOnWriteArrayList<>();
        AtomicInteger events = new AtomicInteger();
        Set<Integer> absent = ConcurrentHashMap.newKeySet();
        Simulation device = Simulation.parse(DEVICE, "device.yaml", 1, CLOCK);
        ModbusServer server = device.serve(model -> ModbusServer.tcp(
                        new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), model)
                .units(new UnitId(1), new UnitId(2))
                .connections(ConnectionPolicy.allowAll())
                .writes(ServerAccess.writes(List.of("127.0.0.0/8", "::1"), List.of()).and(request -> {
                    writes.add(request.function().value());
                    return !absent.contains(request.function().value());
                }))
                .listener(e -> events.incrementAndGet())
                .build());
        server.start();
        return new TestSite(dir, server, writes, absent, events);
    }

    /** The directory. */
    public Path dir() {
        return dir;
    }

    /** The number of the events of the device, such as the connection of a client. */
    public int clients() {
        return events.get();
    }

    /** {@code host:port} of the device. */
    public String address() {
        return "127.0.0.1:" + server.port();
    }

    /** A host whose configuration and state are in the directory, and that has no serial port. */
    public Host host() {
        return host(port -> {
            throw new IllegalStateException("no serial port");
        });
    }

    /** A host with serial ports. */
    public Host host(Function<Target.Serial, SerialChannel> serialPorts) {
        Confirmer confirmer = question -> {
            questions.add(question);
            return answer;
        };
        return Host.of(Map.of("MODBUS_CONFIG_DIR", dir.resolve("config").toString(),
                "MODBUS_STATE_DIR", dir.resolve("state").toString()), dir, "Linux", confirmer, serialPorts, clock)
                .inDirectory(dir);
    }

    /** Runs a command against the device, as unit 1. */
    public CliRun device(String... args) {
        List<String> all = new ArrayList<>(List.of("--tcp", address(), "-u", "1"));
        all.addAll(Arrays.asList(args));
        return run(all.toArray(String[]::new));
    }

    /** Runs a command. */
    public CliRun run(String... args) {
        return CliRun.of(host(), args);
    }

    /** Writes a file of the directory. */
    public Path file(String name, String text) throws IOException {
        Path file = dir.resolve(name);
        Files.createDirectories(file.getParent());
        return Files.writeString(file, text);
    }

    /** The JSON document of an output. */
    public static Map<String, Object> json(CliRun run) {
        try {
            return JsonReader.readObject(run.out());
        } catch (JsonException e) {
            throw new AssertionError(run.out() + run.err(), e);
        }
    }

    @Override
    public void close() {
        server.close();
    }
}
