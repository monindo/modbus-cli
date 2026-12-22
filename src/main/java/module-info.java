/**
 * The {@code modbus} command. The module exports no package: its reference is the command reference, which
 * {@code modbus describe} gives in JSON. The command classes are open to picocli only, which sets their options.
 */
module com.monindo.protocol.modbus.cli {
    requires com.monindo.protocol.modbus.client;
    requires com.monindo.protocol.modbus.server;
    requires com.monindo.protocol.modbus.serial.jserialcomm;
    requires java.logging;
    requires java.net.http;
    requires java.xml;
    requires jdk.httpserver;
    requires jdk.unsupported;
    requires info.picocli;
    requires org.snakeyaml.engine;

    opens com.monindo.protocol.modbus.cli to info.picocli;
    opens com.monindo.protocol.modbus.cli.command to info.picocli;
}
