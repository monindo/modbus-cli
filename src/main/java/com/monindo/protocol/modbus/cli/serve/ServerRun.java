package com.monindo.protocol.modbus.cli.serve;

import com.monindo.protocol.modbus.UnitId;
import com.monindo.protocol.modbus.cli.CliException;
import com.monindo.protocol.modbus.cli.Context;
import com.monindo.protocol.modbus.cli.ExitCode;
import com.monindo.protocol.modbus.cli.config.Addresses;
import com.monindo.protocol.modbus.cli.config.Pem;
import com.monindo.protocol.modbus.cli.config.SiteProfile;
import com.monindo.protocol.modbus.cli.config.Target;
import com.monindo.protocol.modbus.cli.config.Targets;
import com.monindo.protocol.modbus.cli.output.Text;
import com.monindo.protocol.modbus.server.ModbusDataModel;
import com.monindo.protocol.modbus.server.ModbusServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * A running server of the CLI.
 *
 * @param server the server
 * @param where what it listens on, for a person
 */
public record ServerRun(ModbusServer server, String where) implements AutoCloseable {

    /** The default listen address. */
    public static final String DEFAULT_LISTEN = "127.0.0.1:1502";

    /**
     * Builds and starts a server: on the serial port of {@code --serial}, else on TCP.
     *
     * @param units the units that the server answers
     * @throws CliException with {@link ExitCode#USAGE} for settings that are not valid, with
     *         {@link ExitCode#INTERNAL} when the port cannot be opened
     */
    public static ServerRun start(Context context, ModbusDataModel model, List<UnitId> units, String listen,
            List<String> allowFrom, List<String> allowWrite, List<String> allowWriteRole) {
        boolean serial = context.options().targetKeys().containsKey("serial");
        if (!allowWriteRole.isEmpty() && (serial || context.options().tlsFiles() == null)) {
            throw new CliException(ExitCode.USAGE, "--allow-write-role needs --tls-files: a role is in a client "
                    + "certificate");
        }
        if (!serial && context.options().targetKeys().size() > 0) {
            throw new CliException(ExitCode.USAGE, "a server takes --listen or --serial, not the options of a "
                    + "target");
        }
        ModbusServer.Builder builder;
        String where;
        if (serial) {
            if (listen != null || !allowFrom.isEmpty()) {
                throw new CliException(ExitCode.USAGE, "--listen and --allow-from are for TCP, not for --serial");
            }
            Target.Serial s = (Target.Serial) Targets.of(context.options().targetKeys(), "--").orElseThrow();
            if (units.stream().anyMatch(u -> u.value() < 1 || u.value() > 247)) {
                throw new CliException(ExitCode.USAGE, "on a serial line the unit ids are 1 to 247");
            }
            builder = ModbusServer.serial(() -> context.host().serialChannel(s), s.mode(), s.settings(),
                    units.get(0), model);
            where = s.describe();
        } else {
            return tcp(context, model, units, listen, allowFrom, allowWrite, allowWriteRole,
                    Optional.ofNullable(context.options().tlsFiles()).map(f -> context.session().tlsFiles()));
        }
        return run(context, builder, units, allowWrite, allowWriteRole, where, false);
    }

    /**
     * Builds and starts a TCP server, whatever the target options say: a gateway forwards to the target.
     *
     * @param tls the files of Modbus/TCP Security of this server, or empty for plain TCP
     * @throws CliException as {@link #start}
     */
    public static ServerRun tcp(Context context, ModbusDataModel model, List<UnitId> units, String listen,
            List<String> allowFrom, List<String> allowWrite, List<String> allowWriteRole,
            Optional<SiteProfile.TlsFiles> tls) {
        var hp = Addresses.hostPort(listen != null ? listen : DEFAULT_LISTEN,
                tls.isPresent() ? Targets.TLS_PORT : Targets.TCP_PORT, "--listen");
        InetAddress address = Addresses.literal(hp.host(), "--listen");
        ModbusServer.Builder builder = ModbusServer.tcp(new InetSocketAddress(address, hp.port()), model)
                .connections(ServerAccess.connections(allowFrom, address.isLoopbackAddress()));
        tls.ifPresent(files -> builder.tls(Pem.tls(files)));
        return run(context, builder, units, allowWrite, allowWriteRole,
                (tls.isPresent() ? "tls " : "tcp ") + Text.escape(hp.host()) + ":", true);
    }

    private static ServerRun run(Context context, ModbusServer.Builder builder, List<UnitId> units,
            List<String> allowWrite, List<String> allowWriteRole, String where, boolean port) {
        ModbusServer server = builder.units(units.toArray(UnitId[]::new))
                .writes(ServerAccess.writes(allowWrite, allowWriteRole))
                .anomalyReports(context.options().anomalyReports())
                .listener(context::libraryEvent)
                .build();
        try {
            server.start();
        } catch (IOException e) {
            server.close();
            throw new CliException(ExitCode.INTERNAL, "the server cannot start: " + Text.oneLine(e.getMessage()));
        }
        String at = port ? where + server.port() : where;
        context.progress("listening", Map.of("where", at, "units", units.stream().map(UnitId::value).toList(), "writes",
                !allowWrite.isEmpty() || !allowWriteRole.isEmpty()));
        return new ServerRun(server, at);
    }

    @Override
    public void close() {
        server.close();
    }
}
