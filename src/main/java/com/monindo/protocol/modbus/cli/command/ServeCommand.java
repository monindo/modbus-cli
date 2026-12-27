package com.monindo.protocol.modbus.cli.command;

import com.monindo.protocol.modbus.UnitId;
import com.monindo.protocol.modbus.cli.CliException;
import com.monindo.protocol.modbus.cli.Context;
import com.monindo.protocol.modbus.cli.ExitCode;
import com.monindo.protocol.modbus.cli.config.Addresses;
import com.monindo.protocol.modbus.cli.config.Durations;
import com.monindo.protocol.modbus.cli.config.Limits;
import com.monindo.protocol.modbus.cli.config.SecureFiles;
import com.monindo.protocol.modbus.cli.output.OutputFormat;
import com.monindo.protocol.modbus.cli.output.Table;
import com.monindo.protocol.modbus.cli.output.Text;
import com.monindo.protocol.modbus.cli.serve.MetricsEndpoint;
import com.monindo.protocol.modbus.cli.serve.Publisher;
import com.monindo.protocol.modbus.cli.serve.ServeConfig;
import com.monindo.protocol.modbus.cli.serve.ServerAccess;
import com.monindo.protocol.modbus.cli.serve.ServerRun;
import com.monindo.protocol.modbus.server.ConnectionPolicy;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import picocli.CommandLine.Command;
import picocli.CommandLine.Mixin;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;

/** {@code serve}: publishes the values of scripts, files, HTTP addresses and standard input as a Modbus server. */
@Command(name = "serve", description = "Publish values from programs, files, HTTP, standard input or generators as a "
        + "Modbus server. It runs until --duration or Ctrl+C. Writes are refused without --allow-write.")
public final class ServeCommand extends BaseCommand {

    @Parameters(paramLabel = "CONFIG", description = "The configuration file in YAML.")
    private String file;

    @Mixin
    private ServerOptions server;

    @Option(names = "--check", description = "Check the file and read each program, file and HTTP source once. No "
            + "on-write program runs and no server starts.")
    private boolean check;

    @Option(names = "--watch-config", description = "Load the file again when it changes. SIGHUP does the same.")
    private boolean watch;

    @Option(names = "--metrics", paramLabel = "HOST[:PORT]", description = "Serve GET /metrics on this address, port "
            + "9464 by default. It has no authentication.")
    private String metrics;

    @Option(names = "--metrics-allow-from", paramLabel = "ADDRESS", description = "A client address or subnet, such "
            + "as 192.0.2.0/24, that may read the metrics; repeat it, at most 32 times. Needed when --metrics is not "
            + "a loopback address. This computer may always read them.")
    private List<String> metricsAllowFrom = new ArrayList<>();

    public ServeCommand(Context context) {
        super(context, "serve");
    }

    @Override
    public List<OutputFormat> outputs() {
        return TABLE_JSON;
    }

    @Override
    public String schema() {
        return "modbus-cli/serve-check/1";
    }

    private Path path() {
        return context.host().directory().resolve(file).toAbsolutePath();
    }

    private ServeConfig load() {
        Integer option = context.options().unit();
        try {
            return ServeConfig.parse(SecureFiles.read(path(), Limits.MAX_CONFIG_BYTES), file, path().getParent(),
                    option != null ? option : 1);
        } catch (IOException e) {
            throw new CliException(ExitCode.USAGE, Text.escape(file) + ": cannot be read: " + SecureFiles.reason(e));
        }
    }

    @Override
    public Integer call() {
        OutputFormat format = format();
        ServeConfig config = load();
        try (Publisher publisher = new Publisher(config, path().getParent(), context.host().clock(),
                context::diagnostic)) {
            if (check) {
                return check(publisher, format);
            }
            serve(publisher, config);
            return ExitCode.SUCCESS.code();
        }
    }

    private int check(Publisher publisher, OutputFormat format) {
        List<Map<String, Object>> rows = publisher.check();
        boolean failed = rows.stream().anyMatch(r -> r.get("error") != null);
        if (format == OutputFormat.JSON) {
            Map<String, Object> doc = document();
            doc.put("sources", rows);
            json(doc);
        } else {
            if (!rows.isEmpty()) {
                Table t = new Table("UNIT", "POINT", "VALUE", "ERROR");
                rows.forEach(r -> t.row(r.get("unit"), r.get("point"), r.get("value") == null ? "" : r.get("value"),
                        r.get("error") == null ? "" : r.get("error")));
                context.print(t.render());
            }
            context.println(file + ": the file is valid" + (failed ? "; some sources failed" : ""));
        }
        return failed ? ExitCode.PARTIAL.code() : ExitCode.SUCCESS.code();
    }

    private void serve(Publisher publisher, ServeConfig config) {
        List<UnitId> units = config.units().stream().map(UnitId::new).toList();
        AtomicBoolean hangUp = new AtomicBoolean();
        InetSocketAddress metricsAddress = metricsAddress();
        if (metricsAddress == null && !metricsAllowFrom.isEmpty()) {
            throw new CliException(ExitCode.USAGE, "--metrics-allow-from goes with --metrics");
        }
        ConnectionPolicy readers = metricsAddress == null ? null : ServerAccess.metricsReaders(metricsAllowFrom,
                metricsAddress.getAddress().isLoopbackAddress());
        ServerRun run = server.start(context, publisher, units);
        try (run; MetricsEndpoint endpoint = metrics(publisher, metricsAddress, readers)) {
            publisher.start();
            if (publisher.readsStandardInput()) {
                publisher.readStandardInput(context.host().stdin());
            }
            context.println("serving " + config.points().size() + " points of unit " + config.units() + " on "
                    + run.where() + (server.writable() ? "" : ", writes refused"));
            if (endpoint != null) {
                context.progress("metrics", Map.of("where", endpoint.address().getHostString() + ":"
                        + endpoint.address().getPort()));
                context.println("metrics on " + endpoint.address().getHostString() + ":"
                        + endpoint.address().getPort() + "/metrics");
            }
            context.flush();
            context.host().onHangUp(() -> hangUp.set(true));
            until(publisher, hangUp);
        }
    }

    private void until(Publisher publisher, AtomicBoolean hangUp) {
        Loops loop = new Loops(context);
        Duration duration = server.time();
        long end = duration == null ? Long.MAX_VALUE : System.nanoTime() + duration.toNanos();
        String applied = digest();
        String seen = applied;
        long left;
        while ((left = end == Long.MAX_VALUE ? Long.MAX_VALUE : end - System.nanoTime()) > 0) {
            if (!loop.pause(Duration.ofNanos(Math.min(left, 500_000_000L)))) {
                return;
            }
            boolean reload = hangUp.getAndSet(false);
            if (watch) {
                // Two equal reads in a row: the file is not in the middle of a write.
                String now = digest();
                reload |= now.equals(seen) && !now.equals(applied);
                seen = now;
            }
            if (reload) {
                applied = digest();
                reload(publisher);
            }
        }
    }

    private String digest() {
        try {
            return SecureFiles.read(path(), Limits.MAX_CONFIG_BYTES);
        } catch (IOException e) {
            return "";
        }
    }

    private void reload(Publisher publisher) {
        try {
            if (publisher.reload(load())) {
                context.diagnostic("reload: the configuration is loaded again");
            } else {
                context.diagnostic("reload: refused: the unit ids changed; restart serve");
            }
        } catch (CliException e) {
            context.diagnostic("reload: refused, the old configuration stays: " + Text.oneLine(e.getMessage()));
        }
    }

    private InetSocketAddress metricsAddress() {
        if (metrics == null) {
            return null;
        }
        var hp = Addresses.hostPort(metrics, 9464, "--metrics");
        return new InetSocketAddress(Addresses.literal(hp.host(), "--metrics"), hp.port());
    }

    private static MetricsEndpoint metrics(Publisher publisher, InetSocketAddress address,
            ConnectionPolicy readers) {
        if (address == null) {
            return null;
        }
        try {
            return MetricsEndpoint.start(address, readers, publisher::metrics);
        } catch (IOException e) {
            throw new CliException(ExitCode.INTERNAL, "--metrics cannot listen: " + Text.oneLine(e.getMessage()));
        }
    }
}
