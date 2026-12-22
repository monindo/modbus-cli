package com.monindo.protocol.modbus.cli.command;

import com.monindo.protocol.modbus.cli.point.References;
import com.monindo.protocol.modbus.cli.BuildInfo;
import com.monindo.protocol.modbus.cli.CliException;
import com.monindo.protocol.modbus.cli.CommandRunner;
import com.monindo.protocol.modbus.cli.Context;
import com.monindo.protocol.modbus.cli.ExitCode;
import com.monindo.protocol.modbus.cli.Session;
import com.monindo.protocol.modbus.cli.config.Addresses;
import com.monindo.protocol.modbus.cli.config.Durations;
import com.monindo.protocol.modbus.cli.config.SiteProfile;
import com.monindo.protocol.modbus.cli.output.OutputFormat;
import com.monindo.protocol.modbus.cli.output.Text;
import com.monindo.protocol.modbus.cli.ui.UiServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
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

/** {@code ui}: the web explorer, on a loopback address of this computer. */
@Command(name = "ui", description = "Explore the target in a web browser on this computer: find units, read points "
        + "and ranges, and write with a confirmation in the page. Listens on a loopback address only. Runs until "
        + "Ctrl+C.")
public final class UiCommand extends BaseCommand {

    @Option(names = "--listen", paramLabel = "ADDRESS:PORT", description = "The loopback address and the TCP port "
            + "of the page. Default: 127.0.0.1 and a free port. Other computers cannot connect.")
    private String listen;

    @Option(names = "--duration", paramLabel = "DURATION", description = "Stop after this time, 1s to 30d.")
    private String duration;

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
        InetSocketAddress address = address();
        Session session = context.session();
        CommandRunner runner = new InProcess(context, context.options().readOnly(),
                confirmer -> context.host().forRequester("ui", confirmer));
        String target = session.target().describe();
        UiServer.Info info = new UiServer.Info(session.profile().map(SiteProfile::name).orElse(null), target,
                session.readOnlyReason().orElse(null), BuildInfo.load().cli(), points(session));
        CountDownLatch stop = new CountDownLatch(1);
        UiServer server;
        try {
            server = UiServer.start(address, runner, info, context.host().clock(), context::trace);
        } catch (IOException e) {
            throw new CliException(ExitCode.USAGE, "ui: cannot listen: " + Text.oneLine(e.getMessage()));
        }
        try {
            Runnable unhook = context.host().onShutdown("modbus-ui-stop", () -> {
                stop.countDown();
                server.close();
            });
            try {
                context.println(server.url().toString());
                context.note("ui: open the address above in a browser of this computer. It holds the key of this "
                        + "session: do not share it. " + (info.readOnly() == null ? "Each change asks for your "
                        + "confirmation in the page." : "Changes are refused, because " + info.readOnly() + ".")
                        + " Stop with Ctrl+C.");
                context.flush();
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

    private static List<Map<String, Object>> points(Session session) {
        List<Map<String, Object>> points = new ArrayList<>();
        session.profile().ifPresent(profile -> profile.points().forEach(p -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("name", p.name());
            m.put("unit", session.unit(References.unit(p)).value());
            m.put("table", p.table().label());
            m.put("address", p.address());
            m.put("writable", p.table().writable());
            points.add(m);
        }));
        return points;
    }

    private InetSocketAddress address() {
        if (listen == null) {
            return new InetSocketAddress(InetAddress.getLoopbackAddress(), 0);
        }
        var hp = Addresses.hostPort(listen, 0, "--listen");
        InetAddress address = Addresses.literal(hp.host(), "--listen");
        if (!address.isLoopbackAddress()) {
            throw new CliException(ExitCode.USAGE, "--listen: the explorer listens on a loopback address only, "
                    + "such as 127.0.0.1:8080");
        }
        return new InetSocketAddress(address, hp.port());
    }
}
