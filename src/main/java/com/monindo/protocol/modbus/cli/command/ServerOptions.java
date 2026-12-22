package com.monindo.protocol.modbus.cli.command;

import com.monindo.protocol.modbus.UnitId;
import com.monindo.protocol.modbus.cli.CliException;
import com.monindo.protocol.modbus.cli.Context;
import com.monindo.protocol.modbus.cli.ExitCode;
import com.monindo.protocol.modbus.cli.config.Durations;
import com.monindo.protocol.modbus.cli.serve.ServerRun;
import com.monindo.protocol.modbus.server.ModbusDataModel;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import picocli.CommandLine.Option;

/** The options of a command that runs a server. */
final class ServerOptions {

    @Option(names = "--listen", paramLabel = "HOST[:PORT]", description = "The TCP address to listen on. Default: "
            + "127.0.0.1:1502. With --tls-files the server speaks Modbus/TCP Security. With the global option "
            + "--serial the server is on the serial line instead.")
    String listen;

    @Option(names = "--allow-from", paramLabel = "ADDRESS", description = "A client address or subnet that may "
            + "connect. Needed when the server listens on the network.")
    List<String> allowFrom = new ArrayList<>();

    @Option(names = "--allow-write", paramLabel = "ADDRESS", description = "A client address or subnet that may write "
            + "the writable points; 'line' for the master of a serial line. Without it every write is refused.")
    List<String> allowWrite = new ArrayList<>();

    @Option(names = "--allow-write-role", paramLabel = "ROLE", description = "A role of a client certificate that may "
            + "write the writable points. Needs --tls-files.")
    List<String> allowWriteRole = new ArrayList<>();

    @Option(names = "--duration", paramLabel = "DURATION", description = "Stop after this time.")
    String duration;

    boolean writable() {
        return !allowWrite.isEmpty() || !allowWriteRole.isEmpty();
    }

    Duration time() {
        if (duration == null) {
            return null;
        }
        return Durations.parse(duration).filter(d -> Durations.within(d, Duration.ofMillis(100), Duration.ofDays(30)))
                .orElseThrow(() -> new CliException(ExitCode.USAGE, "--duration: 100ms to 30d"));
    }

    ServerRun start(Context context, ModbusDataModel model, List<UnitId> units) {
        time();
        ServerRun run = ServerRun.start(context, model, units, listen, allowFrom, allowWrite, allowWriteRole);
        context.session().beforeStop(run::close);
        return run;
    }

    /** Waits for the end of the run, then closes the server. */
    void await(Context context, ServerRun run) {
        try (run) {
            Duration d = time();
            Loops loop = new Loops(context);
            loop.pause(d != null ? d : Duration.ofDays(36_500));
        }
    }
}
