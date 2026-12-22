package com.monindo.protocol.modbus.cli.config;

import com.monindo.protocol.modbus.cli.CliException;
import com.monindo.protocol.modbus.cli.ExitCode;
import com.monindo.protocol.modbus.cli.output.Text;
import com.monindo.protocol.modbus.tls.ModbusTls;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.SecureRandom;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.security.spec.InvalidKeySpecException;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;

/** The TLS settings from PEM files. */
public final class Pem {

    private static final String BEGIN = "-----BEGIN PRIVATE KEY-----";
    private static final String END = "-----END PRIVATE KEY-----";

    private static final SecureRandom RANDOM = new SecureRandom();

    private Pem() {
    }

    /**
     * Makes the settings of Modbus/TCP Security.
     *
     * @param files the certificate chain, the key and the authorities
     * @return the settings
     * @throws CliException with {@link ExitCode#USAGE} for a file that cannot be read or does not fit
     */
    public static ModbusTls tls(SiteProfile.TlsFiles files) {
        byte[] secret = new byte[16];
        RANDOM.nextBytes(secret);
        char[] password = HexFormat.of().formatHex(secret).toCharArray();
        try {
            KeyStore identity = emptyStore();
            List<Certificate> chain = certificates(files.certificate());
            identity.setKeyEntry("identity", key(files.key()), password, chain.toArray(new Certificate[0]));
            KeyStore trust = emptyStore();
            int i = 0;
            for (Path ca : files.ca()) {
                for (Certificate c : certificates(ca)) {
                    trust.setCertificateEntry("ca-" + i++, c);
                }
            }
            return ModbusTls.builder().identity(identity, password).trust(trust)
                    .verifyHostname(files.verifyHostname()).build();
        } catch (GeneralSecurityException | IOException e) {
            throw new CliException(ExitCode.USAGE, "the TLS files cannot be used: " + Text.oneLine(e.getMessage()));
        } finally {
            java.util.Arrays.fill(password, '\0');
        }
    }

    private static KeyStore emptyStore() throws GeneralSecurityException, IOException {
        KeyStore store = KeyStore.getInstance("PKCS12");
        store.load(null, null);
        return store;
    }

    /** The certificates of a PEM file. */
    public static List<Certificate> certificates(Path file) {
        try {
            byte[] bytes = SecureFiles.read(file, Limits.MAX_CONFIG_BYTES).getBytes(StandardCharsets.UTF_8);
            List<Certificate> all = new ArrayList<>(CertificateFactory.getInstance("X.509")
                    .generateCertificates(new ByteArrayInputStream(bytes)));
            if (all.isEmpty()) {
                throw new CliException(ExitCode.USAGE, file + ": no certificate");
            }
            return all;
        } catch (GeneralSecurityException | IOException e) {
            throw new CliException(ExitCode.USAGE, file + ": not a certificate file that can be read");
        }
    }

    /** The PKCS#8 private key of a PEM file. The message of a failure never holds a part of the file. */
    public static PrivateKey key(Path file) {
        String text;
        try {
            text = SecureFiles.read(file, Limits.MAX_CONFIG_BYTES);
        } catch (IOException e) {
            throw new CliException(ExitCode.USAGE, file + ": cannot be read: " + SecureFiles.reason(e));
        }
        int from = text.indexOf(BEGIN);
        int to = text.indexOf(END);
        if (from < 0 || to < from) {
            throw new CliException(ExitCode.USAGE, file + ": no unencrypted PKCS#8 key (BEGIN PRIVATE KEY)");
        }
        byte[] der;
        try {
            der = Base64.getMimeDecoder().decode(text.substring(from + BEGIN.length(), to).strip());
        } catch (IllegalArgumentException e) {
            throw new CliException(ExitCode.USAGE, file + ": the key is not valid");
        }
        for (String algorithm : List.of("EC", "RSA", "Ed25519")) {
            try {
                return KeyFactory.getInstance(algorithm).generatePrivate(new PKCS8EncodedKeySpec(der));
            } catch (InvalidKeySpecException e) {
                // try the next algorithm
            } catch (GeneralSecurityException e) {
                throw new CliException(ExitCode.INTERNAL, "no " + algorithm + " in this Java runtime");
            }
        }
        throw new CliException(ExitCode.USAGE, file + ": the key is not an EC, RSA or Ed25519 key");
    }
}
