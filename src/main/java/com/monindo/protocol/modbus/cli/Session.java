package com.monindo.protocol.modbus.cli;

import com.monindo.protocol.modbus.ModbusException;
import com.monindo.protocol.modbus.UnitId;
import com.monindo.protocol.modbus.cli.config.Dirs;
import com.monindo.protocol.modbus.cli.config.Durations;
import com.monindo.protocol.modbus.cli.config.Limits;
import com.monindo.protocol.modbus.cli.config.Pem;
import com.monindo.protocol.modbus.cli.config.Profiles;
import com.monindo.protocol.modbus.cli.config.SecureFiles;
import com.monindo.protocol.modbus.cli.config.SiteProfile;
import com.monindo.protocol.modbus.cli.config.Target;
import com.monindo.protocol.modbus.cli.config.Targets;
import com.monindo.protocol.modbus.cli.config.Yaml;
import com.monindo.protocol.modbus.cli.output.Text;
import com.monindo.protocol.modbus.cli.safety.AuditTrail;
import com.monindo.protocol.modbus.client.ModbusClient;
import com.monindo.protocol.modbus.serial.SocketSerialChannel;
import com.monindo.protocol.modbus.serial.UdpSerialChannel;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;

/**
 * The session of one run: the site profile, the target, the client and the audit trail. Each is made when a command
 * first asks for it, and {@link #close()} releases them. Not thread-safe, except {@link #stop()}.
 */
public final class Session implements AutoCloseable {

    /** The environment variable that names the site. */
    public static final String SITE_ENV = "MODBUS_SITE";
    /** The environment variable that turns the read-only lock on. */
    public static final String READ_ONLY_ENV = "MODBUS_READ_ONLY";

    private final Context context;
    private final Dirs dirs;
    private final String id = UUID.randomUUID().toString();
    private Optional<SiteProfile> profile;
    private Target target;
    // The shutdown hook closes the client from its own thread.
    private final AtomicReference<ModbusClient> client = new AtomicReference<>();
    private AuditTrail audit;
    private Runnable unhook = () -> { };
    private final List<Runnable> stopActions = new CopyOnWriteArrayList<>();
    private volatile boolean stopped;

    Session(Context context) {
        this.context = context;
        this.dirs = Dirs.of(context.host());
    }

    /** The random identifier of this run: the session of the audit trail. */
    public String id() {
        return id;
    }

    /** The directories of the CLI. */
    public Dirs dirs() {
        return dirs;
    }

    /**
     * The site profile: {@code --site}, else {@code MODBUS_SITE}, else the default site.
     *
     * @return the profile, or empty when no site is chosen
     * @throws CliException with {@link ExitCode#USAGE} if the chosen profile does not exist or is not valid
     */
    public Optional<SiteProfile> profile() {
        if (profile == null) {
            Profiles profiles = new Profiles(dirs);
            Optional<String> name = Optional.ofNullable(context.options().site())
                    .or(() -> context.host().env(SITE_ENV)).or(profiles::defaultSite);
            profile = name.map(profiles::load);
        }
        return profile;
    }

    /**
     * Whether every change is refused: {@code --read-only}, {@code MODBUS_READ_ONLY=1}, or {@code read-only: true}
     * in the profile.
     *
     * @return the reason of the lock, or empty when changes are allowed
     */
    public Optional<String> readOnlyReason() {
        if (context.options().readOnly()) {
            return Optional.of("--read-only is given");
        }
        Optional<String> env = context.host().env(READ_ONLY_ENV);
        if (env.isPresent() && (env.get().equals("1") || Ascii.equalsIgnoreCase(env.get(), "true"))) {
            return Optional.of(READ_ONLY_ENV + " is set");
        }
        if (profile().map(SiteProfile::readOnly).orElse(false)) {
            return Optional.of("the site profile '" + profile().get().name() + "' is read-only; only an edit of the "
                    + "profile file removes the lock");
        }
        return Optional.empty();
    }

    /** The target: the options, else the site profile. */
    public Target target() {
        if (target == null) {
            target = Targets.of(context.options().targetKeys(), "--")
                    .or(() -> profile().flatMap(SiteProfile::target))
                    .orElseThrow(() -> new CliException(ExitCode.USAGE, "no target: give --tcp, --tls, --serial, "
                            + "--rtu-tcp, --ascii-tcp or --rtu-udp, or a site profile with a target"));
        }
        return target;
    }

    /** The unit id of a request: {@code --unit}, else the unit of the point, else of the profile, else the default. */
    public UnitId unit(java.util.OptionalInt pointUnit) {
        Integer option = context.options().unit();
        int unit;
        if (option != null) {
            unit = option;
        } else if (pointUnit.isPresent()) {
            unit = pointUnit.getAsInt();
        } else {
            unit = profile().map(SiteProfile::unit).orElse(java.util.OptionalInt.empty())
                    .orElse(target().serialFrames() ? 1 : UnitId.TCP_DIRECT.value());
        }
        if (unit < 0 || unit > 255) {
            throw new CliException(ExitCode.USAGE, "--unit: a unit id is 0 to 255");
        }
        return new UnitId(unit);
    }

    /** The time to wait for an answer: {@code --timeout}, else the profile, else 1 second. */
    public Duration timeout() {
        String text = context.options().timeout();
        if (text == null) {
            return profile().flatMap(SiteProfile::timeout).orElse(Limits.TIMEOUT);
        }
        return Durations.parse(text)
                .filter(d -> Durations.within(d, Limits.MIN_TIMEOUT, Limits.MAX_TIMEOUT))
                .orElseThrow(() -> new CliException(ExitCode.USAGE, "--timeout: a duration from 100ms to 60s"));
    }

    /** The retries of a read. */
    public int retries() {
        Integer n = context.options().retries();
        int retries = n != null ? n : profile().map(SiteProfile::retries).orElse(java.util.OptionalInt.empty())
                .orElse(Limits.RETRIES);
        if (retries < 0 || retries > Limits.MAX_RETRIES) {
            throw new CliException(ExitCode.USAGE, "--retries: 0 to " + Limits.MAX_RETRIES);
        }
        return retries;
    }

    /** The files of Modbus/TCP Security: {@code --tls-files}, else the profile. */
    public SiteProfile.TlsFiles tlsFiles() {
        String file = context.options().tlsFiles();
        if (file == null) {
            return profile().flatMap(SiteProfile::tls).orElseThrow(() -> new CliException(ExitCode.USAGE,
                    "Modbus/TCP Security needs --tls-files, or a site profile with a tls section"));
        }
        return tlsFiles(file);
    }

    /** Reads a YAML file that names the certificate, the key and the authorities. */
    public SiteProfile.TlsFiles tlsFiles(String file) {
        Path path = context.host().directory().resolve(file);
        try {
            Yaml.YamlMap m = Yaml.readMap(SecureFiles.read(path, Limits.MAX_CONFIG_BYTES), path.toString());
            SiteProfile.TlsFiles files = SiteProfile.tlsFiles(m,
                    Optional.ofNullable(path.getParent()).orElse(context.host().directory()));
            m.noOtherKeys();
            return files;
        } catch (IOException e) {
            throw new CliException(ExitCode.USAGE, path + ": cannot be read: " + SecureFiles.reason(e));
        }
    }

    /** A builder of a client of the target, with the settings of the run. */
    public ModbusClient.Builder builder() {
        ModbusClient.Builder b = switch (target()) {
            case Target.Tcp t -> {
                ModbusClient.Builder tcp = ModbusClient.tcp(t.host(), t.port());
                yield t.tls() ? tcp.tls(Pem.tls(tlsFiles())) : tcp;
            }
            case Target.Serial s -> ModbusClient.serial(() -> context.host().serialChannel(s), s.mode(),
                    s.settings());
            case Target.Framed f -> {
                InetSocketAddress remote = new InetSocketAddress(f.host(), f.port());
                yield ModbusClient.serial(() -> f.udp() ? UdpSerialChannel.to(remote)
                        : SocketSerialChannel.connectTo(new InetSocketAddress(f.host(), f.port()), timeout()),
                        f.mode(), com.monindo.protocol.modbus.serial.SerialSettings.DEFAULT);
            }
        };
        return b.requestTimeout(timeout()).connectTimeout(timeout()).readRetries(retries()).autoReconnect(false)
                .anomalyReports(context.options().anomalyReports()).listener(context::libraryEvent);
    }

    /** The client of the run, connected. Made at the first call. */
    public ModbusClient client() {
        ModbusClient c = client.get();
        if (c == null) {
            c = builder().build();
            client.set(c);
            unhook = context.host().onShutdown("modbus-stop", this::stop);
            await(c.connect());
        }
        return c;
    }

    /**
     * Waits for a result of the libraries.
     *
     * @param <T> the type
     * @param stage the result
     * @return the value
     * @throws ModbusException the failure of the request
     */
    public static <T> T await(CompletionStage<T> stage) {
        try {
            return stage.toCompletableFuture().join();
        } catch (CompletionException e) {
            if (e.getCause() instanceof ModbusException m) {
                throw m;
            }
            throw e;
        }
    }

    /** The audit trail of the state directory. */
    public AuditTrail audit() {
        if (audit == null) {
            audit = new AuditTrail(dirs.state(), id, context.host().clock());
        }
        return audit;
    }

    /**
     * Adds an action that runs when the process stops on SIGINT or SIGTERM, before the client closes.
     *
     * @param action the action; it must return soon
     * @return removes the action
     */
    public Runnable beforeStop(Runnable action) {
        stopActions.add(action);
        return () -> stopActions.remove(action);
    }

    /** Whether {@link #stop()} ran: a loop of a command ends. */
    public boolean stopped() {
        return stopped;
    }

    /** Stops the run: the actions of {@link #beforeStop}, then the client. Safe from any thread. */
    public void stop() {
        stopped = true;
        for (Runnable action : stopActions) {
            try {
                action.run();
            } catch (RuntimeException e) {
                context.diagnostic("warning: " + Text.oneLine(String.valueOf(e.getMessage())));
            }
        }
        closeClient();
    }

    private void closeClient() {
        ModbusClient c = client.getAndSet(null);
        if (c != null) {
            c.close();
        }
    }

    @Override
    public void close() {
        unhook.run();
        closeClient();
    }
}
