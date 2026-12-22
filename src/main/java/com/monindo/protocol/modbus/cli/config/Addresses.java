package com.monindo.protocol.modbus.cli.config;

import com.monindo.protocol.modbus.cli.CliException;
import com.monindo.protocol.modbus.cli.ExitCode;
import com.monindo.protocol.modbus.cli.output.Text;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.regex.Pattern;

/** Host and port texts: {@code host}, {@code host:port}, {@code [v6]:port}. */
public final class Addresses {

    private static final Pattern IPV4 = Pattern.compile("[0-9]{1,3}(\\.[0-9]{1,3}){3}");

    private Addresses() {
    }

    /**
     * A host and a port.
     *
     * @param host the host name or address, without brackets
     * @param port the port
     */
    public record HostPort(String host, int port) {
    }

    /**
     * Reads {@code HOST[:PORT]}. An IPv6 address with a port is in brackets.
     *
     * @param text the text
     * @param defaultPort the port when the text has none; 0 requires a port
     * @param what the option or key, for the message
     * @return the host and port
     * @throws CliException with {@link ExitCode#USAGE} for a text that is not valid
     */
    public static HostPort hostPort(String text, int defaultPort, String what) {
        String t = text.strip();
        String host = t;
        String port = null;
        if (t.startsWith("[")) {
            int end = t.indexOf(']');
            if (end < 0 || end + 1 < t.length() && t.charAt(end + 1) != ':') {
                throw bad(what, text);
            }
            host = t.substring(1, end);
            port = end + 1 < t.length() ? t.substring(end + 2) : null;
        } else if (t.indexOf(':') >= 0 && t.indexOf(':') == t.lastIndexOf(':')) {
            host = t.substring(0, t.indexOf(':'));
            port = t.substring(t.indexOf(':') + 1);
        }
        if (host.isEmpty() || host.length() > 253) {
            throw bad(what, text);
        }
        int number = defaultPort;
        if (port != null) {
            try {
                number = Integer.parseInt(port);
            } catch (NumberFormatException e) {
                throw bad(what, text);
            }
        }
        if (number < 1 || number > 65_535) {
            throw bad(what, text);
        }
        return new HostPort(host, number);
    }

    /**
     * A literal IP address; no name is resolved.
     *
     * @param text the address, IPv4 or IPv6, without a port
     * @param what the option or key, for the message
     * @return the address
     * @throws CliException with {@link ExitCode#USAGE} if the text is not a literal address
     */
    public static InetAddress literal(String text, String what) {
        String t = text.strip();
        boolean v6 = t.contains(":") && t.matches("[0-9A-Fa-f:.%]+");
        if (!IPV4.matcher(t).matches() && !v6) {
            throw new CliException(ExitCode.USAGE, what + ": '" + Text.escape(text) + "' is not an IP address");
        }
        try {
            return InetAddress.getByName(t);
        } catch (UnknownHostException e) {
            throw new CliException(ExitCode.USAGE, what + ": '" + Text.escape(text) + "' is not an IP address");
        }
    }

    private static CliException bad(String what, String text) {
        return new CliException(ExitCode.USAGE, what + ": expected HOST[:PORT], but was '" + Text.escape(text) + "'");
    }
}
