package com.monindo.protocol.modbus.cli;

import static org.assertj.core.api.Assertions.assertThat;

import com.monindo.protocol.modbus.support.TestPki;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.time.Duration;
import java.util.Base64;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Modbus/TCP Security with PEM files: {@code sim} and the client commands. */
class TlsTest {

    @TempDir
    Path dir;

    private static String pem(String label, byte[] der) {
        return "-----BEGIN " + label + "-----\n"
                + Base64.getMimeEncoder(64, "\n".getBytes(StandardCharsets.US_ASCII)).encodeToString(der)
                + "\n-----END " + label + "-----\n";
    }

    private void files(String name, String role) throws IOException, GeneralSecurityException {
        KeyStore identity = TestPki.identity("cli", name, role);
        String alias = identity.aliases().nextElement();
        StringBuilder chain = new StringBuilder();
        for (var c : identity.getCertificateChain(alias)) {
            chain.append(pem("CERTIFICATE", c.getEncoded()));
        }
        Files.writeString(dir.resolve(name + ".crt"), chain);
        Files.writeString(dir.resolve(name + ".key"),
                pem("PRIVATE KEY", identity.getKey(alias, TestPki.PASSWORD.toCharArray()).getEncoded()));
        Files.writeString(dir.resolve("ca.crt"),
                pem("CERTIFICATE", TestPki.trust("cli").getCertificate("ca").getEncoded()));
        Files.writeString(dir.resolve(name + ".yaml"), "certificate: " + name + ".crt\nkey: " + name
                + ".key\nca: [ca.crt]\n");
    }

    @Test
    void readOverTls() throws Exception {
        files("server", null);
        files("client", "operator");
        try (TestSite site = TestSite.start(dir)) {
            // The certificates of the test are valid from now.
            site.clock = java.time.Clock.systemUTC();
            int port;
            try (ServerSocket s = new ServerSocket(0)) {
                port = s.getLocalPort();
            }
            StringWriter out = new StringWriter();
            StringWriter err = new StringWriter();
            Thread sim = Thread.ofPlatform().start(() -> Main.run(new String[] {"--tls-files", "server.yaml", "sim",
                "--listen", "127.0.0.1:" + port}, new PrintWriter(out, true), new PrintWriter(err, true), false,
                    site.host()));
            try {
                long end = System.nanoTime() + Duration.ofSeconds(10).toNanos();
                while (!out.toString().contains("simulating") && sim.isAlive() && System.nanoTime() < end) {
                    Thread.sleep(10);
                }
                String target = "127.0.0.1:" + port;
                CliRun read = site.run("--tls", target, "--tls-files", "client.yaml", "-u", "1", "read", "hr:0");
                assertThat(read.code()).as(read.err() + err).isZero();
                CliRun doctor = site.run("--tls", target, "--tls-files", "client.yaml", "-u", "1", "doctor");
                assertThat(doctor.code()).as(doctor.out()).isZero();
                assertThat(doctor.out()).contains("tls files", "valid until");
                site.run("--tls", target, "--tls-files", "client.yaml", "site", "add", "secure");
                assertThat(site.run("--site", "secure", "-u", "1", "read", "hr:0").code()).isZero();
                assertThat(site.run("site", "show", "secure").out()).contains("verifyHostname");
            } finally {
                sim.interrupt();
                sim.join(Duration.ofSeconds(10));
            }
        }
    }

    @Test
    void badTlsFiles() throws Exception {
        files("client", "operator");
        try (TestSite site = TestSite.start(dir)) {
            assertThat(site.run("--tls", "127.0.0.1:1", "read", "hr:0").err()).contains("--tls-files");
            assertThat(site.run("--tls", "127.0.0.1:1", "--tls-files", "none.yaml", "read", "hr:0").code())
                    .isEqualTo(2);
            site.file("empty.pem", "");
            for (String yaml : new String[] {"certificate: empty.pem\nkey: client.key\nca: [ca.crt]\n",
                "certificate: client.crt\nkey: empty.pem\nca: [ca.crt]\n",
                "certificate: client.crt\nkey: none\nca: [ca.crt]\n",
                "certificate: client.crt\nkey: client.key\nca: []\n",
                "certificate: client.crt\nkey: client.key\nca: [client.key]\n"}) {
                site.file("bad.yaml", yaml);
                assertThat(site.run("--tls", "127.0.0.1:1", "--tls-files", "bad.yaml", "read", "hr:0").code())
                        .as(yaml).isEqualTo(2);
            }
            assertThat(site.run("--tls", "127.0.0.1:1", "--tls-files", "bad.yaml", "doctor").code()).isEqualTo(6);
        }
    }
}
