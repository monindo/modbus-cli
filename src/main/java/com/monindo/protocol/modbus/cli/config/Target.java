package com.monindo.protocol.modbus.cli.config;

import com.monindo.protocol.modbus.serial.SerialMode;
import com.monindo.protocol.modbus.serial.SerialSettings;
import com.monindo.protocol.modbus.serial.jserialcomm.HalfDuplex;

/** Where the devices are: a TCP server, a serial line, or a serial line behind a TCP or UDP converter. */
public sealed interface Target {

    /** The text of the target in messages and in the audit trail. */
    String describe();

    /**
     * Modbus TCP, or Modbus/TCP Security with TLS.
     *
     * @param host the host name or address
     * @param port the port
     * @param tls whether the connection uses TLS
     */
    record Tcp(String host, int port, boolean tls) implements Target {
        @Override
        public String describe() {
            return (tls ? "tls:" : "tcp:") + (host.indexOf(':') >= 0 ? "[" + host + "]" : host) + ":" + port;
        }
    }

    /**
     * A serial port of this computer.
     *
     * @param port the name of the port
     * @param mode RTU or ASCII
     * @param settings the line settings
     * @param halfDuplex how the adapter switches between send and receive
     */
    record Serial(String port, SerialMode mode, SerialSettings settings, HalfDuplex halfDuplex) implements Target {
        @Override
        public String describe() {
            return "serial:" + port + " (" + mode + ", " + settings.baudRate() + " baud, " + settings.parity() + ")";
        }
    }

    /**
     * RTU or ASCII frames over a TCP or UDP connection to a serial converter.
     *
     * @param host the host
     * @param port the port
     * @param mode RTU or ASCII
     * @param udp UDP in place of TCP
     */
    record Framed(String host, int port, SerialMode mode, boolean udp) implements Target {
        @Override
        public String describe() {
            return (mode == SerialMode.RTU ? "rtu" : "ascii") + (udp ? "-udp:" : "-tcp:") + host + ":" + port;
        }
    }

    /** Whether the frames are those of a serial line: unit 0 is then a broadcast. */
    default boolean serialFrames() {
        return !(this instanceof Tcp);
    }
}
