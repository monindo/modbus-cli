package com.monindo.protocol.modbus.cli.command;

import com.monindo.protocol.modbus.cli.CliException;
import com.monindo.protocol.modbus.cli.Context;
import com.monindo.protocol.modbus.cli.ExitCode;
import com.monindo.protocol.modbus.cli.config.Addresses;
import com.monindo.protocol.modbus.cli.config.Limits;
import com.monindo.protocol.modbus.cli.config.SecureFiles;
import com.monindo.protocol.modbus.cli.output.OutputFormat;
import com.monindo.protocol.modbus.cli.output.Text;
import com.monindo.protocol.modbus.cli.tls.TestCertificates;
import java.io.IOException;
import java.net.InetAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;

/** {@code tls}: certificates for a test network of Modbus/TCP Security. */
@Command(name = "tls", description = "Certificates for Modbus/TCP Security.")
public final class TlsCommand extends BaseCommand {

    public TlsCommand(Context context) {
        super(context, "tls");
    }

    @Override
    public Integer call() {
        throw new CliException(ExitCode.USAGE, "give a subcommand: tls cert");
    }

    /** {@code tls cert}. */
    @Command(name = "cert", description = "Make test certificates in a directory: a certificate authority, a server "
            + "certificate and client certificates with their Modbus role. Also a --tls-files file for each. The "
            + "authority of the directory is used again. No file is replaced. For tests, not for a plant.")
    public static final class Cert extends BaseCommand {

        private static final Pattern NAME = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]{0,31}");
        private static final Pattern HOST = Pattern.compile("[A-Za-z0-9][A-Za-z0-9.-]{0,62}");
        private static final Pattern ROLE = Pattern.compile("[ -~]{1,64}");

        @Option(names = "--server", paramLabel = "HOST", description = "A name or an IP address of the server; "
                + "repeatable. Makes server.pem.")
        private List<String> server = new ArrayList<>();

        @Option(names = "--client", paramLabel = "NAME[=ROLE]", description = "A client certificate NAME.pem, with "
                + "its Modbus role; repeatable.")
        private List<String> clients = new ArrayList<>();

        @Option(names = "--days", defaultValue = "365", description = "Days that the certificates are valid, 1 to "
                + "3650 (${DEFAULT-VALUE}).")
        private int days;

        @Parameters(paramLabel = "DIRECTORY", description = "Where the files go.")
        private String directory;

        public Cert(Context context) {
            super(context, "tls cert");
        }

        @Override
        public Integer call() {
            OutputFormat format = format();
            if (days < 1 || days > 3650) {
                throw new CliException(ExitCode.USAGE, "--days: 1 to 3650");
            }
            if (server.isEmpty() && clients.isEmpty()) {
                throw new CliException(ExitCode.USAGE, "give --server HOST, --client NAME[=ROLE], or both");
            }
            Path dir = context.host().directory().resolve(directory);
            Instant from = context.host().clock().instant().minus(Duration.ofHours(1));
            Instant to = from.plus(Duration.ofDays(days));
            Map<String, TestCertificates.Subject> subjects = subjects();
            List<String> names = new ArrayList<>(subjects.keySet());
            for (String name : names) {
                for (String file : List.of(name + ".pem", name + "-key.pem", name + "-tls.yaml")) {
                    if (Files.exists(dir.resolve(file))) {
                        throw new CliException(ExitCode.USAGE, dir.resolve(file) + " exists: no file is replaced");
                    }
                }
            }
            List<String> written = new ArrayList<>();
            try {
                TestCertificates.Issued ca = authority(dir, from, to, written);
                for (Map.Entry<String, TestCertificates.Subject> e : subjects.entrySet()) {
                    String name = e.getKey();
                    TestCertificates.Issued issued = TestCertificates.issue(ca, e.getValue(), from, to);
                    write(dir, name + ".pem", TestCertificates.pem(issued.certificate()), written);
                    write(dir, name + "-key.pem", TestCertificates.pem(issued.key()), written);
                    write(dir, name + "-tls.yaml", "certificate: " + name + ".pem\nkey: " + name
                            + "-key.pem\nca: [ca.pem]\n", written);
                }
            } catch (IOException e) {
                throw new CliException(ExitCode.INTERNAL, "the certificates cannot be written: "
                        + SecureFiles.reason(e));
            } catch (GeneralSecurityException e) {
                throw new CliException(ExitCode.USAGE, "the certificates cannot be made: "
                        + Text.oneLine(e.getMessage()));
            }
            if (format == OutputFormat.JSON) {
                Map<String, Object> doc = document();
                doc.put("directory", dir.toString());
                doc.put("files", written);
                json(doc);
            } else {
                written.forEach(f -> context.println(dir.resolve(f).toString()));
            }
            context.note("ca-key.pem can sign more certificates: keep it private, and delete it after the test.");
            return ExitCode.SUCCESS.code();
        }

        private Map<String, TestCertificates.Subject> subjects() {
            Map<String, TestCertificates.Subject> subjects = new LinkedHashMap<>();
            if (!server.isEmpty()) {
                List<String> dns = new ArrayList<>();
                List<InetAddress> addresses = new ArrayList<>();
                for (String h : server) {
                    if (h.contains(":") || h.matches("[0-9.]+")) {
                        addresses.add(Addresses.literal(h, "--server"));
                    } else if (HOST.matcher(h).matches()) {
                        dns.add(h);
                    } else {
                        throw new CliException(ExitCode.USAGE, "--server: '" + Text.escape(h) + "' is not a host "
                                + "name or an IP address");
                    }
                }
                subjects.put("server", new TestCertificates.Subject(server.get(0), true, dns, addresses,
                        Optional.empty()));
            }
            for (String c : clients) {
                int equals = c.indexOf('=');
                String name = equals < 0 ? c : c.substring(0, equals);
                Optional<String> role = equals < 0 ? Optional.empty() : Optional.of(c.substring(equals + 1));
                if (!NAME.matcher(name).matches() || name.equals("ca") || name.equals("server")
                        || role.map(r -> !ROLE.matcher(r).matches()).orElse(false)) {
                    throw new CliException(ExitCode.USAGE, "--client: NAME or NAME=ROLE, the name not 'ca' or "
                            + "'server', but was '" + Text.escape(c) + "'");
                }
                if (subjects.put(name, new TestCertificates.Subject(name, false, List.of(), List.of(), role))
                        != null) {
                    throw new CliException(ExitCode.USAGE, "--client: the name '" + name + "' is given twice");
                }
            }
            return subjects;
        }

        private static TestCertificates.Issued authority(Path dir, Instant from, Instant to, List<String> written)
                throws IOException, GeneralSecurityException {
            Path certificate = dir.resolve("ca.pem");
            Path key = dir.resolve("ca-key.pem");
            if (Files.exists(certificate) || Files.exists(key)) {
                return TestCertificates.read(SecureFiles.read(certificate, Limits.MAX_CONFIG_BYTES),
                        SecureFiles.read(key, Limits.MAX_CONFIG_BYTES));
            }
            TestCertificates.Issued ca = TestCertificates.ca("modbus test authority", from, to);
            write(dir, "ca.pem", TestCertificates.pem(ca.certificate()), written);
            write(dir, "ca-key.pem", TestCertificates.pem(ca.key()), written);
            return ca;
        }

        private static void write(Path dir, String file, String content, List<String> written) throws IOException {
            SecureFiles.write(dir.resolve(file), content);
            written.add(file);
        }
    }
}
