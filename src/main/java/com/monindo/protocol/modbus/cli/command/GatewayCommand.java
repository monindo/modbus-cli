package com.monindo.protocol.modbus.cli.command;

import com.monindo.protocol.modbus.ExceptionCode;
import com.monindo.protocol.modbus.UnitId;
import com.monindo.protocol.modbus.cli.CliException;
import com.monindo.protocol.modbus.cli.Context;
import com.monindo.protocol.modbus.cli.ExitCode;
import com.monindo.protocol.modbus.cli.Session;
import com.monindo.protocol.modbus.cli.config.Limits;
import com.monindo.protocol.modbus.cli.config.SecureFiles;
import com.monindo.protocol.modbus.cli.config.SiteProfile;
import com.monindo.protocol.modbus.cli.config.Yaml;
import com.monindo.protocol.modbus.cli.gateway.ForwardingModel;
import com.monindo.protocol.modbus.cli.output.Text;
import com.monindo.protocol.modbus.cli.safety.AuditTrail;
import com.monindo.protocol.modbus.cli.serve.ServerRun;
import com.monindo.protocol.modbus.client.ModbusClient;
import com.monindo.protocol.modbus.server.ModbusDataException;
import com.monindo.protocol.modbus.server.RequestContext;
import java.io.IOException;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.locks.ReentrantLock;
import picocli.CommandLine.Command;
import picocli.CommandLine.Mixin;
import picocli.CommandLine.Option;

/** {@code gateway}: forwards the requests of Modbus TCP clients to a target. */
@Command(name = "gateway", description = "Forward Modbus TCP clients to a target, such as a serial line.")
public final class GatewayCommand extends BaseCommand {

    public GatewayCommand(Context context) {
        super(context, "gateway");
    }

    @Override
    public Integer call() {
        throw new CliException(ExitCode.USAGE, "give a subcommand: gateway run");
    }

    /** {@code gateway run}. */
    @Command(name = "run", description = "Listen on TCP and forward each request to the same unit id of the target "
            + "(--serial, --tcp, --rtu-tcp, ...). Without --allow-write every write is refused. Diagnostics, event "
            + "and maker functions are not forwarded. Runs until Ctrl+C.")
    public static final class Run extends BaseCommand {

        @Option(names = "--units", paramLabel = "LIST", required = true, description = "The unit ids to forward, "
                + "such as 1-10,20. Unit 0 is not forwarded.")
        private String units;

        @Option(names = "--listen-tls", paramLabel = "FILE", description = "Serve Modbus/TCP Security, with the "
                + "certificate, key and authorities of this YAML file. --tls-files stays for the target.")
        private String listenTls;

        @Mixin
        private ServerOptions server;

        /**
         * One write at a time, so that the trail has their order. Not a monitor: before Java 24, a virtual thread that
         * waits in one keeps its carrier thread, and the client then has none left to receive the answer.
         */
        private final ReentrantLock forwarding = new ReentrantLock();

        private boolean auditFailed;

        public Run(Context context) {
            super(context, "gateway run");
        }

        @Override
        public Integer call() {
            format();
            server.time();
            if (server.writable()) {
                Optional<String> lock = context.session().readOnlyReason();
                if (lock.isPresent()) {
                    throw new CliException(ExitCode.REFUSED, "refused: --allow-write, but read-only, because "
                            + lock.get());
                }
                context.session().audit().open();
            }
            if (context.host().agent().isPresent()) {
                throw new CliException(ExitCode.REFUSED, "refused: an agent cannot run 'gateway run'");
            }
            List<UnitId> list = Ranges.parse(units, 1, 255, "--units").stream().map(UnitId::new).toList();
            if (!server.allowWriteRole.isEmpty() && listenTls == null) {
                throw new CliException(ExitCode.USAGE, "--allow-write-role needs --listen-tls: a role is in a client "
                        + "certificate");
            }
            Optional<SiteProfile.TlsFiles> tls = Optional.ofNullable(listenTls).map(context.session()::tlsFiles);
            try (ModbusClient client = context.session().builder().autoReconnect(true).build()) {
                Session.connect(client);
                ForwardingModel model = new ForwardingModel(client, this::forward);
                ServerRun run = ServerRun.tcp(context, model, list, server.listen, server.allowFrom,
                        server.allowWrite, server.allowWriteRole, tls);
                context.session().beforeStop(run::close);
                context.note("gateway: " + run.where() + " to " + context.session().target().describe() + ", units "
                        + Text.oneLine(units) + (server.writable() ? ", writes allowed for the given clients"
                        : ", every write refused") + ". Stop with Ctrl+C.");
                context.flush();
                server.await(context, run);
            }
            return ExitCode.SUCCESS.code();
        }

        private void forward(RequestContext request, int address, List<Integer> sent, Runnable send) {
            forwarding.lock();
            try {
                forwardOne(request, address, sent, send);
            } finally {
                forwarding.unlock();
            }
        }

        private void forwardOne(RequestContext request, int address, List<Integer> sent, Runnable send) {
            if (auditFailed) {
                throw new ModbusDataException(ExceptionCode.SERVER_DEVICE_FAILURE);
            }
            // The model gives each failure of the target as a data exception; anything else stays "error".
            String result = "error";
            try {
                send.run();
                result = "ok";
            } catch (ModbusDataException e) {
                result = "exception:" + e.exceptionCode().value();
                throw e;
            } finally {
                record(request, address, sent, result);
            }
        }

        private void record(RequestContext request, int address, List<Integer> sent, String result) {
            AuditTrail audit = context.session().audit();
            Map<String, Object> line = new LinkedHashMap<>();
            line.put("via", "gateway");
            line.put("command", "gateway run");
            line.put("site", context.session().profile().map(p -> (Object) p.name()).orElse(null));
            line.put("target", context.session().target().describe());
            line.put("client", request.peer().map(p -> (Object) p.getHostAddress()).orElse(null));
            line.put("unit", request.unit().value());
            line.put("service", "forward");
            line.put("function", request.function().value());
            line.put("address", address < 0 ? null : address);
            line.put("sent", sent);
            line.put("result", result);
            context.progress("write", line);
            try {
                audit.record(line);
            } catch (IOException e) {
                auditFailed = true;
                context.diagnostic("error: the audit trail " + audit.file() + " cannot be written: further writes "
                        + "are refused: " + Text.oneLine(e.getMessage()));
            }
        }
    }
}
