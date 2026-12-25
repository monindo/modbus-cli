package com.monindo.protocol.modbus.cli.tls;

import com.monindo.protocol.modbus.cli.output.Text;
import java.security.cert.CertPathBuilderException;
import java.security.cert.CertPathValidatorException;
import java.security.cert.CertificateException;
import java.security.cert.CertificateExpiredException;
import java.security.cert.CertificateNotYetValidException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import javax.net.ssl.SSLException;

/**
 * Why a TLS handshake failed, from the causes of the failure that the Java runtime gives. The texts of the runtime
 * can hold text of a certificate: they are escaped.
 *
 * @param reason what is wrong, on one line
 * @param fix what to do about it
 */
public record HandshakeFailure(String reason, String fix) {

    private static final int MAX_CAUSES = 16;

    /**
     * The reason of a failure.
     *
     * @param failure the failure, with its causes
     * @return the reason, or empty when no TLS handshake failed
     */
    public static Optional<HandshakeFailure> of(Throwable failure) {
        List<Throwable> causes = new ArrayList<>();
        for (Throwable t = failure; t != null && causes.size() < MAX_CAUSES; t = t.getCause()) {
            causes.add(t);
        }
        Optional<Throwable> tls = causes.stream().filter(SSLException.class::isInstance).findFirst();
        if (tls.isEmpty()) {
            return Optional.empty();
        }
        // The causes of an expired certificate also say that the path is not valid: look for the dates first.
        if (causes.stream().anyMatch(CertificateExpiredException.class::isInstance)) {
            return Optional.of(new HandshakeFailure("the certificate of the server or of its authority has expired",
                    "renew the certificate, and check the clock of this computer"));
        }
        if (causes.stream().anyMatch(CertificateNotYetValidException.class::isInstance)) {
            return Optional.of(new HandshakeFailure(
                    "the certificate of the server or of its authority is not valid yet",
                    "check the clock of this computer, then the dates of the certificate"));
        }
        for (Throwable t : causes) {
            String message = String.valueOf(t.getMessage());
            if (t instanceof CertificateException
                    && (message.startsWith("No subject alternative") || message.startsWith("No name matching"))) {
                return Optional.of(new HandshakeFailure(
                        "the certificate of the server is for another name (" + Text.oneLine(message) + ")",
                        "use a name or address that the certificate holds, or renew the certificate"));
            }
        }
        if (causes.stream().anyMatch(t -> t instanceof CertPathBuilderException
                || t instanceof CertPathValidatorException)) {
            return Optional.of(new HandshakeFailure("the certificate of the server is not trusted ("
                    + Text.oneLine(causes.get(causes.size() - 1).getMessage()) + ")",
                    "give the authority that signed it in 'ca' of the TLS files"));
        }
        return Optional.of(new HandshakeFailure(
                "the TLS handshake failed (" + Text.oneLine(tls.get().getMessage()) + ")",
                "check the certificates of both sides, and that the port speaks Modbus/TCP Security"));
    }
}
