package com.monindo.protocol.modbus.cli.command;

import com.monindo.protocol.modbus.cli.CliException;
import com.monindo.protocol.modbus.cli.Context;
import com.monindo.protocol.modbus.cli.ExitCode;
import com.monindo.protocol.modbus.cli.config.Addresses;
import com.monindo.protocol.modbus.cli.config.Durations;
import com.monindo.protocol.modbus.cli.config.SecureFiles;
import com.monindo.protocol.modbus.cli.config.SiteProfile;
import com.monindo.protocol.modbus.cli.output.OutputFormat;
import com.monindo.protocol.modbus.cli.output.Text;
import com.monindo.protocol.modbus.cli.ui.Desk;
import com.monindo.protocol.modbus.cli.ui.UiServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;

/** {@code ui}: the page of the command in a web browser, on a loopback address of this computer. */
@Command(name = "ui", description = "Work with a device in a web browser on this computer: read, watch and write "
        + "points, find units, check a device, compare, simulate and more. Each change asks for a confirmation in the "
        + "page. Without a target or a default site, the page asks for the site or the device. Listens on a loopback address only. "
        + "Runs until Ctrl+C, or until Quit in the page.")
public final class UiCommand extends BaseCommand {

    @Option(names = "--listen", paramLabel = "ADDRESS:PORT", description = "The loopback address and the TCP port "
            + "of the page. Default: 127.0.0.1 and a free port. Other computers cannot connect.")
    private String listen;

    @Option(names = "--duration", paramLabel = "DURATION", description = "Stop after this time, 1s to 30d.")
    private String duration;

    @Option(names = "--open", description = "Also open the page in the default browser of this computer.")
    private boolean open;

    @Option(names = "--idle", paramLabel = "DURATION", description = "Stop by itself after this time without an open "
            + "page, 10s to 30d. It never stops while a task runs. Default: no limit.")
    private String idle;

    @Option(names = "--serve-config", paramLabel = "FILE", description = "A configuration that the page may run with "
            + "'serve', which starts the programs that it names. Can be repeated, at most 16 times. The page can run "
            + "no other.")
    private List<String> serveConfig = new ArrayList<>();

    public UiCommand(Context context) {
        super(context, "ui");
    }

    @Override
    public List<OutputFormat> outputs() {
        return List.of(OutputFormat.TABLE);
    }

    @Override
    public String schema() {
        return null;
    }

    @Override
    public Integer call() {
        if (context.options().dryRun() || context.options().yes()) {
            throw new CliException(ExitCode.USAGE, "--yes and --dry-run do not apply to ui: the page asks before "
                    + "each change");
        }
        if (context.host().agent().isPresent()) {
            throw new CliException(ExitCode.REFUSED, "refused: an agent cannot run 'ui'");
        }
        Duration time = duration == null ? null : Durations.parse(duration)
                .filter(d -> Durations.within(d, Duration.ofSeconds(1), Duration.ofDays(30)))
                .orElseThrow(() -> new CliException(ExitCode.USAGE, "--duration: 1s to 30d"));
        Optional<Duration> unused = Optional.ofNullable(idle).map(i -> Durations.parse(i)
                .filter(d -> Durations.within(d, Duration.ofSeconds(10), Duration.ofDays(30)))
                .orElseThrow(() -> new CliException(ExitCode.USAGE, "--idle: 10s to 30d")));
        InetSocketAddress address = address();
        Desk desk = new Desk(context.host(), start(), context.options().anomalyReports(), context.options().verbose());
        CountDownLatch stop = new CountDownLatch(1);
        UiServer server;
        try {
            server = UiServer.start(address, context.host(), desk, context.session().dirs().state(), context::trace);
        } catch (IOException e) {
            throw new CliException(ExitCode.USAGE, "ui: cannot start: " + SecureFiles.reason(e));
        }
        try {
            Runnable unhook = context.host().onShutdown("modbus-ui-stop", () -> {
                stop.countDown();
                server.close();
            });
            server.stopWith(stop::countDown, unused);
            try {
                context.println(server.url().toString());
                context.note("ui: open the address above in a browser of this computer. It holds the key of this "
                        + "session: do not share it. " + desk.lock()
                                .map(r -> "Changes are refused, because " + r + ".")
                                .orElse("Each change asks for your confirmation in the page.")
                        + " Stop with Ctrl+C.");
                context.flush();
                if (open) {
                    open(server);
                }
                if (time == null) {
                    stop.await();
                } else if (!stop.await(time.toMillis(), TimeUnit.MILLISECONDS)) {
                    context.trace("the duration of " + duration + " is over");
                }
            } finally {
                unhook.run();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            server.close();
        }
        return ExitCode.SUCCESS.code();
    }

    private void open(UiServer server) {
        try {
            if (context.host().openBrowser(server.opener())) {
                return;
            }
        } catch (IOException e) {
            context.trace("ui: " + SecureFiles.reason(e));
        }
        context.note("ui: the browser cannot be started: open the address yourself.");
    }

    /** The options of this run that the operations of the page keep. */
    private Desk.Start start() {
        var o = context.options();
        List<String> keys = o.targetKeys().entrySet().stream().map(e -> "--" + e.getKey() + "=" + e.getValue())
                .toList();
        List<String> target = new ArrayList<>(keys);
        // The default site can change while the page is open: the site of the start stays.
        Optional<String> problem = Optional.empty();
        if (o.site() != null || !keys.isEmpty()) {
            context.session().target();
            context.session().profile().ifPresent(p -> target.add("--site=" + p.name()));
        } else {
            problem = defaultSite(target);
        }
        Optional<Path> tls = Optional.ofNullable(o.tlsFiles()).map(this::file);
        if (!target.isEmpty()) {
            tls.ifPresent(p -> target.add("--tls-files=" + p));
        }
        Map<String, String> settings = new LinkedHashMap<>();
        put(settings, "unit", o.unit());
        put(settings, "timeout", o.timeout());
        put(settings, "retries", o.retries());
        put(settings, "register-writes", o.registerWrites());
        if (serveConfig.size() > Desk.MAX_SERVE) {
            throw new CliException(ExitCode.USAGE, "--serve-config: at most " + Desk.MAX_SERVE + " files");
        }
        List<Path> serve = serveConfig.stream().map(this::file).toList();
        for (Path p : serve) {
            if (!Files.isRegularFile(p)) {
                throw new CliException(ExitCode.USAGE, "--serve-config: " + Text.escape(p.toString())
                        + " is not a file");
            }
        }
        return new Desk.Start(target, problem, keys, settings, o.readOnly(), tls, serve);
    }

    /** Adds the default site. A menu starts the page without a terminal: so the page tells a problem. */
    private Optional<String> defaultSite(List<String> target) {
        Optional<SiteProfile> site;
        try {
            site = context.session().profile();
        } catch (CliException e) {
            return Optional.of(Text.oneLine(e.getMessage()));
        }
        if (site.isPresent() && site.get().target().isEmpty()) {
            return Optional.of("the default site '" + site.get().name() + "' has no address");
        }
        site.ifPresent(p -> target.add("--site=" + p.name()));
        return Optional.empty();
    }

    private static void put(Map<String, String> settings, String key, Object value) {
        if (value != null) {
            settings.put(key, value.toString());
        }
    }

    private Path file(String name) {
        return context.host().directory().resolve(name).toAbsolutePath().normalize();
    }

    private InetSocketAddress address() {
        if (listen == null) {
            return new InetSocketAddress(InetAddress.getLoopbackAddress(), 0);
        }
        var hp = Addresses.hostPort(listen, 0, "--listen");
        InetAddress address = Addresses.literal(hp.host(), "--listen");
        if (!address.isLoopbackAddress()) {
            throw new CliException(ExitCode.USAGE, "--listen: the page listens on a loopback address only, "
                    + "such as 127.0.0.1:8080");
        }
        return new InetSocketAddress(address, hp.port());
    }
}
