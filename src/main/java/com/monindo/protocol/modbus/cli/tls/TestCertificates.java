package com.monindo.protocol.modbus.cli.tls;


import java.io.ByteArrayInputStream;
import java.math.BigInteger;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.security.interfaces.ECPrivateKey;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Certificates for a Modbus/TCP Security test network: a CA, and certificates that it signs for servers and clients.
 * The keys are EC P-256, the signatures ECDSA with SHA-256. A client certificate can name its Modbus role, in the
 * extension that Modbus/TCP Security defines. Built with the JDK only. No state; thread-safe.
 */
public final class TestCertificates {

    /** The extension of a certificate that holds the Modbus role: a UTF8String. */
    static final String ROLE = "1.3.6.1.4.1.50316.802.1";

    /** The name of the curve of the keys. */
    public static final String CURVE = "secp256r1";

    private static final String ECDSA_WITH_SHA256 = "1.2.840.10045.4.3.2";
    private static final String EC_PUBLIC_KEY = "1.2.840.10045.2.1";
    private static final String PRIME256V1 = "1.2.840.10045.3.1.7";
    private static final String COMMON_NAME = "2.5.4.3";
    private static final String SUBJECT_KEY_ID = "2.5.29.14";
    private static final String KEY_USAGE = "2.5.29.15";
    private static final String SUBJECT_ALT_NAME = "2.5.29.17";
    private static final String BASIC_CONSTRAINTS = "2.5.29.19";
    private static final String AUTHORITY_KEY_ID = "2.5.29.35";
    private static final String EXT_KEY_USAGE = "2.5.29.37";
    private static final String SERVER_AUTH = "1.3.6.1.5.5.7.3.1";
    private static final String CLIENT_AUTH = "1.3.6.1.5.5.7.3.2";

    private static final SecureRandom RANDOM = new SecureRandom();

    /**
     * A certificate and its private key.
     *
     * @param certificate the certificate
     * @param key the private key
     */
    public record Issued(X509Certificate certificate, PrivateKey key) {

        /** Checks the components. */
        public Issued {
            Objects.requireNonNull(certificate, "certificate");
            Objects.requireNonNull(key, "key");
        }
    }

    /**
     * What a certificate names.
     *
     * @param name the common name, also a DNS name of a server
     * @param server a certificate of a TLS server; else of a client
     * @param dns the DNS names
     * @param addresses the IP addresses
     * @param role the Modbus role of a client, or empty
     */
    public record Subject(String name, boolean server, List<String> dns, List<InetAddress> addresses,
            Optional<String> role) {

        /** Copies the lists. */
        public Subject {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(role, "role");
            dns = List.copyOf(dns);
            addresses = List.copyOf(addresses);
        }
    }

    private TestCertificates() {
    }

    /**
     * Makes a CA: a new key pair and a self-signed certificate that can sign certificates, but no other CA.
     *
     * @param name the common name of the CA
     * @param from the start of the validity
     * @param to the end of the validity
     * @return the CA
     * @throws GeneralSecurityException if the JDK cannot make the key or the signature
     */
    public static Issued ca(String name, Instant from, Instant to) throws GeneralSecurityException {
        KeyPair keys = keyPair();
        byte[] subject = name(name);
        byte[] keyId = keyId(keys.getPublic());
        List<byte[]> extensions = List.of(
                extension(BASIC_CONSTRAINTS, true, Der.sequence(Der.bool(true), Der.integer(BigInteger.ZERO))),
                extension(KEY_USAGE, true, Der.bits(new byte[] {0x06}, 1)),
                extension(SUBJECT_KEY_ID, false, Der.octets(keyId)));
        byte[] tbs = tbs(subject, from, to, subject, keys.getPublic(), extensions);
        return new Issued(sign(tbs, keys.getPrivate()), keys.getPrivate());
    }

    /**
     * Makes a key pair and a certificate signed by a CA, for a TLS server or a client.
     *
     * @param ca the CA; its key must be an EC key
     * @param subject what the certificate names
     * @param from the start of the validity
     * @param to the end of the validity
     * @return the certificate and its key
     * @throws GeneralSecurityException if the JDK cannot make the key or the signature
     */
    public static Issued issue(Issued ca, Subject subject, Instant from, Instant to) throws GeneralSecurityException {
        KeyPair keys = keyPair();
        List<byte[]> names = new ArrayList<>();
        for (String d : subject.dns()) {
            names.add(Der.implicit(2, d.getBytes(StandardCharsets.US_ASCII)));
        }
        for (InetAddress a : subject.addresses()) {
            names.add(Der.implicit(7, a.getAddress()));
        }
        List<byte[]> extensions = new ArrayList<>();
        extensions.add(extension(BASIC_CONSTRAINTS, true, Der.sequence()));
        extensions.add(extension(KEY_USAGE, true, Der.bits(new byte[] {(byte) 0x80}, 7)));
        extensions.add(extension(EXT_KEY_USAGE, false, Der.sequence(Der.oid(subject.server() ? SERVER_AUTH
                : CLIENT_AUTH))));
        if (!names.isEmpty()) {
            extensions.add(extension(SUBJECT_ALT_NAME, false, Der.sequence(names.toArray(byte[][]::new))));
        }
        subject.role().ifPresent(role -> extensions.add(extension(ROLE, false, Der.utf8(role))));
        extensions.add(extension(SUBJECT_KEY_ID, false, Der.octets(keyId(keys.getPublic()))));
        subjectKeyId(ca.certificate()).ifPresent(id -> extensions.add(extension(AUTHORITY_KEY_ID, false,
                Der.sequence(Der.implicit(0, id)))));
        byte[] tbs = tbs(ca.certificate().getSubjectX500Principal().getEncoded(), from, to, name(subject.name()),
                keys.getPublic(), extensions);
        return new Issued(sign(tbs, ca.key()), keys.getPrivate());
    }

    /**
     * The PEM text of a certificate.
     *
     * @param c the certificate
     * @return the text, {@code CERTIFICATE}
     * @throws GeneralSecurityException if the certificate cannot be encoded
     */
    public static String pem(X509Certificate c) throws GeneralSecurityException {
        return pem("CERTIFICATE", c.getEncoded());
    }

    /**
     * The PEM text of a private key, PKCS#8 without encryption.
     *
     * @param key the key
     * @return the text, {@code PRIVATE KEY}
     */
    public static String pem(PrivateKey key) {
        return pem("PRIVATE KEY", key.getEncoded());
    }

    /**
     * Reads a CA from its PEM files, to sign more certificates with it.
     *
     * @param certificate the text of the certificate
     * @param key the text of its EC private key: {@code PRIVATE KEY} (PKCS#8) or {@code EC PRIVATE KEY} (SEC 1, P-256)
     * @return the CA
     * @throws GeneralSecurityException if a text is not valid, the key is not an EC key, or the key does not belong
     *         to the certificate
     */
    public static Issued read(String certificate, String key) throws GeneralSecurityException {
        X509Certificate c = (X509Certificate) CertificateFactory.getInstance("X.509").generateCertificate(
                new ByteArrayInputStream(certificate.getBytes(StandardCharsets.US_ASCII)));
        byte[] der;
        if (key.contains("-----BEGIN EC PRIVATE KEY-----")) {
            der = Der.sequence(Der.integer(BigInteger.ZERO), Der.sequence(Der.oid(EC_PUBLIC_KEY), Der.oid(PRIME256V1)),
                    Der.octets(unpem(key, "EC PRIVATE KEY")));
        } else {
            der = unpem(key, "PRIVATE KEY");
        }
        PrivateKey k = KeyFactory.getInstance("EC").generatePrivate(new PKCS8EncodedKeySpec(der));
        if (!(k instanceof ECPrivateKey)) {
            throw new GeneralSecurityException("the key is not an EC key");
        }
        byte[] probe = new byte[32];
        RANDOM.nextBytes(probe);
        Signature s = Signature.getInstance("SHA256withECDSA");
        s.initSign(k);
        s.update(probe);
        byte[] sig = s.sign();
        Signature v = Signature.getInstance("SHA256withECDSA");
        v.initVerify(c.getPublicKey());
        v.update(probe);
        if (!v.verify(sig)) {
            throw new GeneralSecurityException("the key does not belong to the certificate");
        }
        return new Issued(c, k);
    }

    private static KeyPair keyPair() throws GeneralSecurityException {
        KeyPairGenerator g = KeyPairGenerator.getInstance("EC");
        g.initialize(new ECGenParameterSpec(CURVE), RANDOM);
        return g.generateKeyPair();
    }

    private static byte[] name(String commonName) {
        return Der.sequence(Der.set(Der.sequence(Der.oid(COMMON_NAME), Der.utf8(commonName))));
    }

    private static byte[] algorithm() {
        return Der.sequence(Der.oid(ECDSA_WITH_SHA256));
    }

    private static byte[] extension(String oid, boolean critical, byte[] value) {
        return critical ? Der.sequence(Der.oid(oid), Der.bool(true), Der.octets(value))
                : Der.sequence(Der.oid(oid), Der.octets(value));
    }

    private static byte[] tbs(byte[] issuer, Instant from, Instant to, byte[] subject, PublicKey key,
            List<byte[]> extensions) {
        byte[] serial = new byte[16];
        RANDOM.nextBytes(serial);
        serial[0] = (byte) ((serial[0] & 0x7f) | 0x40);
        return Der.sequence(Der.explicit(0, Der.integer(BigInteger.TWO)), Der.integer(new BigInteger(1, serial)),
                algorithm(), issuer, Der.sequence(Der.time(from), Der.time(to)), subject, key.getEncoded(),
                Der.explicit(3, Der.sequence(extensions.toArray(byte[][]::new))));
    }

    private static X509Certificate sign(byte[] tbs, PrivateKey signer) throws GeneralSecurityException {
        Signature s = Signature.getInstance("SHA256withECDSA");
        s.initSign(signer, RANDOM);
        s.update(tbs);
        byte[] der = Der.sequence(tbs, algorithm(), Der.bits(s.sign()));
        return (X509Certificate) CertificateFactory.getInstance("X.509").generateCertificate(
                new ByteArrayInputStream(der));
    }

    /** The key identifier: the first 160 bits of the SHA-256 of the public key (RFC 7093, method 1). */
    private static byte[] keyId(PublicKey key) throws GeneralSecurityException {
        byte[] spki = key.getEncoded();
        byte[] point = Arrays.copyOfRange(spki, spki.length - 65, spki.length);
        return Arrays.copyOf(MessageDigest.getInstance("SHA-256").digest(point), 20);
    }

    /** The key identifier in the subject key identifier extension of a certificate, when it has one. */
    private static Optional<byte[]> subjectKeyId(X509Certificate c) {
        byte[] ext = c.getExtensionValue(SUBJECT_KEY_ID);
        if (ext == null) {
            return Optional.empty();
        }
        return contents(ext).flatMap(TestCertificates::contents);
    }

    /** The contents of a DER OCTET STRING, or empty when the octets are not one. */
    private static Optional<byte[]> contents(byte[] der) {
        if (der.length < 2 || der[0] != 0x04) {
            return Optional.empty();
        }
        int len = der[1] & 0xff;
        int start = 2;
        if (len >= 0x80) {
            int n = len & 0x7f;
            if (n < 1 || n > 2 || der.length < 2 + n) {
                return Optional.empty();
            }
            len = 0;
            for (int i = 0; i < n; i++) {
                len = len << 8 | (der[2 + i] & 0xff);
            }
            start = 2 + n;
        }
        return start + len == der.length ? Optional.of(Arrays.copyOfRange(der, start, der.length)) : Optional.empty();
    }

    private static String pem(String label, byte[] der) {
        return "-----BEGIN " + label + "-----\n"
                + Base64.getMimeEncoder(64, "\n".getBytes(StandardCharsets.US_ASCII)).encodeToString(der)
                + "\n-----END " + label + "-----\n";
    }

    private static byte[] unpem(String text, String label) throws GeneralSecurityException {
        String begin = "-----BEGIN " + label + "-----";
        String end = "-----END " + label + "-----";
        int a = text.indexOf(begin);
        int b = text.indexOf(end);
        if (a < 0 || b < a) {
            throw new GeneralSecurityException("no " + label + " in the PEM text");
        }
        try {
            return Base64.getMimeDecoder().decode(text.substring(a + begin.length(), b));
        } catch (IllegalArgumentException e) {
            throw new GeneralSecurityException("the " + label + " is not valid Base64", e);
        }
    }
}
