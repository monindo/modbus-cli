package com.monindo.protocol.modbus.cli.serve;

import com.monindo.protocol.modbus.cli.CliException;
import com.monindo.protocol.modbus.cli.ExitCode;
import com.monindo.protocol.modbus.cli.config.Addresses;
import com.monindo.protocol.modbus.cli.output.Text;
import com.monindo.protocol.modbus.server.ConnectionPolicy;
import com.monindo.protocol.modbus.server.RequestPolicy;
import java.net.InetAddress;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/** Who may connect to a server of the CLI, and who may write. */
public final class ServerAccess {

    /** The {@code --allow-write} word for the master of a serial line, which has no address. */
    public static final String LINE = "line";

    private static final int MAX_METRICS_READERS = 32;

    private ServerAccess() {
    }

    private static ConnectionPolicy entry(String text, String option) {
        int slash = text.indexOf('/');
        InetAddress address = Addresses.literal(slash < 0 ? text : text.substring(0, slash), option);
        int bits = address.getAddress().length * 8;
        if (slash < 0) {
            return ConnectionPolicy.subnet(address, bits);
        }
        try {
            int prefix = Integer.parseInt(text.substring(slash + 1));
            if (prefix >= 0 && prefix <= bits) {
                return ConnectionPolicy.subnet(address, prefix);
            }
        } catch (NumberFormatException e) {
            // reported below
        }
        throw new CliException(ExitCode.USAGE, option + ": '" + Text.escape(text) + "' is not an address or "
                + "address/prefix");
    }

    private static List<ConnectionPolicy> entries(List<String> texts, String option) {
        return new ArrayList<>(texts.stream().filter(t -> !t.equals(LINE)).map(t -> entry(t, option))
                .collect(Collectors.toList()));
    }

    /**
     * Who may connect.
     *
     * @param allowed addresses or subnets of {@code --allow-from}
     * @param loopbackOnly whether the server listens on a loopback address: then loopback clients are permitted
     *        without an entry
     */
    public static ConnectionPolicy connections(List<String> allowed, boolean loopbackOnly) {
        List<ConnectionPolicy> list = entries(allowed, "--allow-from");
        if (list.isEmpty() && !loopbackOnly) {
            throw new CliException(ExitCode.USAGE, "a server that listens on the network needs --allow-from, such as "
                    + "--allow-from 192.168.1.0/24");
        }
        return peer -> list.isEmpty() ? peer.isLoopbackAddress() : list.stream().anyMatch(p -> p.accepts(peer));
    }

    /**
     * Who may read the metrics, besides this computer.
     *
     * @param allowed addresses or subnets of {@code --metrics-allow-from}
     * @param loopbackOnly whether the endpoint listens on a loopback address: then no entry is necessary
     */
    public static ConnectionPolicy metricsReaders(List<String> allowed, boolean loopbackOnly) {
        String option = "--metrics-allow-from";
        if (allowed.size() > MAX_METRICS_READERS) {
            throw new CliException(ExitCode.USAGE, option + ": at most " + MAX_METRICS_READERS + " addresses");
        }
        List<ConnectionPolicy> list = allowed.stream().map(t -> entry(t, option)).toList();
        if (list.isEmpty() && !loopbackOnly) {
            throw new CliException(ExitCode.USAGE, "--metrics: an address that is not loopback needs " + option
                    + ", because the metrics have no authentication");
        }
        return peer -> list.stream().anyMatch(p -> p.accepts(peer));
    }

    /**
     * Who may write.
     *
     * @param allowed the addresses and subnets, and {@link #LINE} for the master of a serial line
     * @param roles the roles of a client certificate
     * @return refuses every write when both lists are empty
     */
    public static RequestPolicy writes(List<String> allowed, List<String> roles) {
        if (allowed.isEmpty() && roles.isEmpty()) {
            return RequestPolicy.denyAll();
        }
        List<ConnectionPolicy> list = entries(allowed, "--allow-write");
        List<String> accepted = List.copyOf(roles);
        boolean line = allowed.contains(LINE);
        return context -> context.role().filter(accepted::contains).isPresent()
                || context.peer().map(peer -> list.stream().anyMatch(p -> p.accepts(peer))).orElse(line);
    }
}
