package com.monindo.protocol.modbus.cli;

import com.monindo.protocol.modbus.cli.output.OutputFormat;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.stream.Collectors;
import picocli.CommandLine.Command;
import picocli.CommandLine.ITypeConverter;
import picocli.CommandLine.IVersionProvider;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Option;
import picocli.CommandLine.ScopeType;
import picocli.CommandLine.Spec;
import picocli.CommandLine.TypeConversionException;

/**
 * The root command {@code modbus}, and the global options. Each global option applies to every command; picocli sets
 * the field of this object when the option is given after any command name. A field is {@code null} when its option
 * is not given, so that the environment and the site profile can give the value.
 */
@Command(name = "modbus", mixinStandardHelpOptions = true, versionProvider = RootCommand.Versions.class,
        synopsisSubcommandLabel = "COMMAND",
        description = "Read and write Modbus devices, be a device, simulate a site, and work with AI agents.")
public final class RootCommand implements Callable<Integer> {

    @Spec
    private CommandSpec spec;

    @Option(names = {"-o", "--output"}, paramLabel = "FORMAT", scope = ScopeType.INHERIT,
            converter = RootCommand.FormatConverter.class,
            description = "Output format: table, json, jsonl, csv or md, as the command allows. " + "Default: table on a terminal when the command has a table, else json.")
    private OutputFormat output;

    @Option(names = "--site", paramLabel = "NAME", scope = ScopeType.INHERIT,
            description = "The site profile to use. Default: the MODBUS_SITE environment variable, else the site of " + "'modbus site use'.")
    private String site;

    @Option(names = "--tcp", paramLabel = "HOST[:PORT]", scope = ScopeType.INHERIT,
            description = "A Modbus TCP server. The default port is 502. No encryption and no authentication.")
    private String tcp;

    @Option(names = "--tls", paramLabel = "HOST[:PORT]", scope = ScopeType.INHERIT,
            description = "A Modbus/TCP Security server. The default port is 802. Needs --tls-files or a site " + "profile with a tls section.")
    private String tls;

    @Option(names = "--tls-files", paramLabel = "FILE", scope = ScopeType.INHERIT,
            description = "A YAML file with the keys certificate, key, ca and verify-hostname (PEM files).")
    private String tlsFiles;

    @Option(names = "--serial", paramLabel = "PORT", scope = ScopeType.INHERIT,
            description = "A serial port of this computer, such as /dev/ttyUSB0 or COM3.")
    private String serial;

    @Option(names = "--rtu-tcp", paramLabel = "HOST:PORT", scope = ScopeType.INHERIT,
            description = "RTU frames over TCP, to a serial converter.")
    private String rtuTcp;

    @Option(names = "--ascii-tcp", paramLabel = "HOST:PORT", scope = ScopeType.INHERIT,
            description = "ASCII frames over TCP, to a serial converter.")
    private String asciiTcp;

    @Option(names = "--rtu-udp", paramLabel = "HOST:PORT", scope = ScopeType.INHERIT,
            description = "RTU frames over UDP, to a serial converter.")
    private String rtuUdp;

    @Option(names = "--mode", paramLabel = "MODE", scope = ScopeType.INHERIT,
            description = "With --serial: rtu or ascii. Default: rtu.")
    private String mode;

    @Option(names = "--baud", paramLabel = "RATE", scope = ScopeType.INHERIT,
            description = "With --serial: the speed. Default: 19200.")
    private String baud;

    @Option(names = "--parity", paramLabel = "PARITY", scope = ScopeType.INHERIT,
            description = "With --serial: even, odd or none. Default: even.")
    private String parity;

    @Option(names = "--data-bits", paramLabel = "N", scope = ScopeType.INHERIT,
            description = "With --serial: the data bits. Default: 8 for rtu, 7 for ascii.")
    private String dataBits;

    @Option(names = "--stop-bits", paramLabel = "N", scope = ScopeType.INHERIT,
            description = "With --serial: the stop bits. Default: 1, or 2 without parity.")
    private String stopBits;

    @Option(names = "--half-duplex", paramLabel = "MODE", scope = ScopeType.INHERIT,
            description = "With --serial: how an RS-485 adapter switches: automatic, driver or rts. " + "Default: automatic.")
    private String halfDuplex;

    @Option(names = {"-u", "--unit"}, paramLabel = "ID", scope = ScopeType.INHERIT,
            description = "The unit id (slave address), 0 to 255. 0 on a serial line is a broadcast. Default: the " + "unit of the point or of the site profile, else 255 over TCP and 1 on a serial line.")
    private Integer unit;

    @Option(names = "--timeout", paramLabel = "DURATION", scope = ScopeType.INHERIT,
            description = "The time to wait for an answer, 100ms to 60s. Default: 1s.")
    private String timeout;

    @Option(names = "--retries", paramLabel = "N", scope = ScopeType.INHERIT,
            description = "The retries of a read, 0 to 10. Default: 0. A write is sent once.")
    private Integer retries;

    @Option(names = "--register-writes", paramLabel = "FUNCTIONS", scope = ScopeType.INHERIT,
            description = "The functions that the device has to write holding registers: both, single (06 only) or "
                    + "multiple (16 only). Default: the site profile, else both: 06 for one register, 16 for more.")
    private String registerWrites;

    @Option(names = "--yes", scope = ScopeType.INHERIT,
            description = "Confirm the change without a question. Needed to change a device when no terminal can ask.")
    private boolean yes;

    @Option(names = "--dry-run", scope = ScopeType.INHERIT,
            description = "Show the requests that would change a device and the values before; send no change.")
    private boolean dryRun;

    @Option(names = "--read-only", scope = ScopeType.INHERIT,
            description = "Refuse every change, with exit code 5. Also MODBUS_READ_ONLY=1, or read-only: true in the " + "site profile.")
    private boolean readOnly;

    @Option(names = "--anomaly-reports", scope = ScopeType.INHERIT,
            description = "Write a report of each protocol anomaly of a device on standard error, as one JSON line.")
    private boolean anomalyReports;

    @Option(names = "--verbose", scope = ScopeType.INHERIT,
            description = "Write each request and its time on standard error.")
    private boolean verbose;

    @Option(names = "--quiet", scope = ScopeType.INHERIT,
            description = "Write the data only: no notes and no warnings on standard error. Errors stay.")
    private boolean quiet;

    /** The target keys that the command line gives, by their names in {@code Targets}. */
    public Map<String, String> targetKeys() {
        Map<String, String> keys = new LinkedHashMap<>();
        put(keys, "tcp", tcp);
        put(keys, "tls", tls);
        put(keys, "serial", serial);
        put(keys, "rtu-tcp", rtuTcp);
        put(keys, "ascii-tcp", asciiTcp);
        put(keys, "rtu-udp", rtuUdp);
        put(keys, "mode", mode);
        put(keys, "baud", baud);
        put(keys, "parity", parity);
        put(keys, "data-bits", dataBits);
        put(keys, "stop-bits", stopBits);
        put(keys, "half-duplex", halfDuplex);
        return keys;
    }

    private static void put(Map<String, String> keys, String key, String value) {
        if (value != null) {
            keys.put(key, value);
        }
    }

    /** {@code --tls-files}, or {@code null}. */
    public String tlsFiles() {
        return tlsFiles;
    }

    /** {@code --unit}, or {@code null}. */
    public Integer unit() {
        return unit;
    }

    /** The output format given on the command line, or {@code null} when none was given. */
    public OutputFormat output() {
        return output;
    }

    /** {@code --site}, or {@code null}. */
    public String site() {
        return site;
    }

    /** {@code --timeout}, or {@code null}. */
    public String timeout() {
        return timeout;
    }

    /** {@code --retries}, or {@code null}. */
    public Integer retries() {
        return retries;
    }

    /** {@code --register-writes}, or {@code null}. */
    public String registerWrites() {
        return registerWrites;
    }

    /** Whether {@code --yes} was given. */
    public boolean yes() {
        return yes;
    }

    /** Whether {@code --dry-run} was given. */
    public boolean dryRun() {
        return dryRun;
    }

    /** Whether {@code --read-only} was given. */
    public boolean readOnly() {
        return readOnly;
    }

    /** Whether {@code --anomaly-reports} was given. */
    public boolean anomalyReports() {
        return anomalyReports;
    }

    /** Whether {@code --verbose} was given. */
    public boolean verbose() {
        return verbose;
    }

    /** Whether {@code --quiet} was given. */
    public boolean quiet() {
        return quiet;
    }

    /** Without a command: the usage on standard error, and a usage error. */
    @Override
    public Integer call() {
        spec.commandLine().usage(spec.commandLine().getErr());
        return ExitCode.USAGE.code();
    }

    /** The text of {@code modbus --version}. */
    public static final class Versions implements IVersionProvider {

        /** Called by picocli. */
        public Versions() {
            // nothing to set
        }

        @Override
        public String[] getVersion() {
            return new String[] {"modbus " + BuildInfo.load().cli()};
        }
    }

    /**
     * Reads an output format from its name on the command line, in lower case. It is here, and not in the output
     * package, because only the command packages are open to picocli.
     */
    public static final class FormatConverter implements ITypeConverter<OutputFormat> {

        /** Called by picocli. */
        public FormatConverter() {
            // nothing to set
        }

        @Override
        public OutputFormat convert(String value) {
            for (OutputFormat f : OutputFormat.values()) {
                if (f.label().equals(value)) {
                    return f;
                }
            }
            throw new TypeConversionException("expected one of " + Arrays.stream(OutputFormat.values())
                    .map(OutputFormat::label).collect(Collectors.joining(", ")) + " but was '" + value + "'");
        }
    }
}
