package com.monindo.protocol.modbus.cli.config;

import com.monindo.protocol.modbus.cli.Ascii;
import com.monindo.protocol.modbus.cli.CliException;
import com.monindo.protocol.modbus.cli.ExitCode;
import com.monindo.protocol.modbus.serial.Parity;
import com.monindo.protocol.modbus.serial.SerialMode;
import com.monindo.protocol.modbus.serial.SerialSettings;
import com.monindo.protocol.modbus.serial.jserialcomm.HalfDuplex;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Makes a {@link Target} from the keys that the command line and the site profile share: one of {@code tcp},
 * {@code tls}, {@code serial}, {@code rtu-tcp}, {@code ascii-tcp}, {@code rtu-udp}, and the line settings.
 */
public final class Targets {

    /** The port of Modbus TCP. */
    public static final int TCP_PORT = 502;
    /** The port of Modbus/TCP Security. */
    public static final int TLS_PORT = 802;
    /** The keys that name a target. */
    public static final List<String> KINDS = List.of("tcp", "tls", "serial", "rtu-tcp", "ascii-tcp", "rtu-udp");
    /** The keys of the line settings. */
    public static final List<String> LINE = List.of("mode", "baud", "parity", "data-bits", "stop-bits",
            "half-duplex");

    private Targets() {
    }

    /**
     * Makes the target of a set of keys.
     *
     * @param keys the keys that are given, with their text
     * @param prefix what comes before a key in a message: {@code --} or {@code target.}
     * @return the target, or empty when no key names one
     * @throws CliException with {@link ExitCode#USAGE} for keys that do not go together or a value that is not valid
     */
    public static Optional<Target> of(Map<String, String> keys, String prefix) {
        List<String> kinds = KINDS.stream().filter(keys::containsKey).toList();
        if (kinds.size() > 1) {
            throw usage("give one of " + prefix + String.join(", " + prefix, kinds));
        }
        boolean line = LINE.stream().anyMatch(keys::containsKey);
        if (kinds.isEmpty()) {
            if (line) {
                throw usage("the line settings go with " + prefix + "serial");
            }
            return Optional.empty();
        }
        String kind = kinds.get(0);
        String value = keys.get(kind);
        if (line && !kind.equals("serial")) {
            throw usage("the line settings go with " + prefix + "serial only");
        }
        return Optional.of(switch (kind) {
            case "tcp", "tls" -> {
                boolean tls = kind.equals("tls");
                Addresses.HostPort h = Addresses.hostPort(value, tls ? TLS_PORT : TCP_PORT, prefix + kind);
                yield new Target.Tcp(h.host(), h.port(), tls);
            }
            case "serial" -> serial(value, keys, prefix);
            default -> {
                // A converter has no standard port.
                Addresses.HostPort h = Addresses.hostPort(value, 0, prefix + kind);
                if (h.port() == 0) {
                    throw usage(prefix + kind + " needs HOST:PORT");
                }
                yield new Target.Framed(h.host(), h.port(),
                        kind.startsWith("rtu") ? SerialMode.RTU : SerialMode.ASCII, kind.endsWith("udp"));
            }
        });
    }

    private static Target serial(String port, Map<String, String> keys, String prefix) {
        if (port.isBlank() || port.length() > 256) {
            throw usage(prefix + "serial needs the name of a port");
        }
        SerialMode mode = choice(keys, prefix, "mode", SerialMode.class, SerialMode.RTU);
        Parity parity = choice(keys, prefix, "parity", Parity.class, Parity.EVEN);
        HalfDuplex duplex = choice(keys, prefix, "half-duplex", HalfDuplex.class, HalfDuplex.AUTOMATIC);
        int baud = number(keys, prefix, "baud", 19_200);
        int data = number(keys, prefix, "data-bits", mode == SerialMode.RTU ? 8 : 7);
        int stop = number(keys, prefix, "stop-bits", parity == Parity.NONE ? 2 : 1);
        try {
            return new Target.Serial(port, mode, new SerialSettings(baud, data, parity, stop), duplex);
        } catch (IllegalArgumentException e) {
            throw usage(e.getMessage());
        }
    }

    private static <E extends Enum<E>> E choice(Map<String, String> keys, String prefix, String key, Class<E> type,
            E fallback) {
        String v = keys.get(key);
        if (v == null) {
            return fallback;
        }
        for (E e : type.getEnumConstants()) {
            if (Ascii.equalsIgnoreCase(e.name(), v)) {
                return e;
            }
        }
        throw usage(prefix + key + " is one of " + java.util.Arrays.stream(type.getEnumConstants())
                .map(e -> e.name().toLowerCase(Locale.ROOT)).collect(java.util.stream.Collectors.joining(", ")));
    }

    private static int number(Map<String, String> keys, String prefix, String key, int fallback) {
        String v = keys.get(key);
        if (v == null) {
            return fallback;
        }
        try {
            return Integer.parseInt(v);
        } catch (NumberFormatException e) {
            throw usage(prefix + key + " must be a number");
        }
    }

    private static CliException usage(String message) {
        return new CliException(ExitCode.USAGE, message);
    }
}
