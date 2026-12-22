package com.monindo.protocol.modbus.cli.command;

import com.monindo.protocol.modbus.UnitId;
import com.monindo.protocol.modbus.cli.CliException;
import com.monindo.protocol.modbus.cli.Context;
import com.monindo.protocol.modbus.cli.ExitCode;
import com.monindo.protocol.modbus.cli.config.Durations;
import com.monindo.protocol.modbus.cli.config.Limits;
import com.monindo.protocol.modbus.cli.config.SecureFiles;
import com.monindo.protocol.modbus.cli.output.OutputFormat;
import com.monindo.protocol.modbus.cli.output.Text;
import com.monindo.protocol.modbus.cli.serve.ServerRun;
import com.monindo.protocol.modbus.cli.sim.Simulation;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;
import picocli.CommandLine.Command;
import picocli.CommandLine.Mixin;
import picocli.CommandLine.Option;

/** {@code modbus sim}: simulated devices. */
@Command(name = "sim", description = "Be one or more simulated devices: a built-in boiler room, a simulation file, or "
        + "the point map of a site. It runs until --duration or Ctrl+C. Writes are refused without --allow-write.")
public final class SimCommand extends BaseCommand {

    @Mixin
    private ServerOptions server;

    @Option(names = "--file", paramLabel = "FILE", description = "A simulation file in YAML.")
    private String file;

    @Option(names = "--map", description = "Simulate the point map of the site profile.")
    private boolean map;

    /** Makes the command. */
    @Option(names = "--from", paramLabel = "SNAPSHOT", description = "Simulate the items of a snapshot.")
    private String from;

    public SimCommand(Context context) {
        super(context, "sim");
    }

    @Override
    public List<OutputFormat> outputs() {
        return List.of(OutputFormat.TABLE);
    }

    @Override
    public String schema() {
        return null;
    }

    private Simulation simulation() {
        Integer option = context.options().unit();
        int unit = option != null ? option : 1;
        if ((map ? 1 : 0) + (file != null ? 1 : 0) + (from != null ? 1 : 0) > 1) {
            throw new CliException(ExitCode.USAGE, "give one of --file, --map and --from");
        }
        if (from != null) {
            Simulation s = Simulation.empty(context.host().clock());
            Snapshots.load(context, from).items().forEach((i, v) -> s.item(i.unit(), i.table(), i.address(), v));
            if (s.size() == 0) {
                throw new CliException(ExitCode.USAGE, "the snapshot has no item");
            }
            return s;
        }
        if (map) {
            List<com.monindo.protocol.modbus.points.Point> points = Points.map(context);
            if (points.isEmpty()) {
                throw new CliException(ExitCode.USAGE, "--map needs a site profile with a point map");
            }
            return Simulation.of(points, unit, context.host().clock());
        }
        if (file != null) {
            try {
                return Simulation.parse(SecureFiles.read(context.host().directory().resolve(file),
                        Limits.MAX_CONFIG_BYTES), file, unit, context.host().clock());
            } catch (IOException e) {
                throw new CliException(ExitCode.USAGE, Text.escape(file) + ": cannot be read: "
                        + SecureFiles.reason(e));
            }
        }
        try (var in = Objects.requireNonNull(Simulation.class.getResourceAsStream("boiler-room.yaml"))) {
            return Simulation.parse(new String(in.readAllBytes(), StandardCharsets.UTF_8), "boiler-room.yaml", unit,
                    context.host().clock());
        } catch (IOException e) {
            throw new CliException(ExitCode.INTERNAL, "the built-in simulation cannot be read");
        }
    }

    @Override
    public Integer call() {
        format();
        Simulation simulation = simulation();
        List<UnitId> units = simulation.units().stream().map(UnitId::new).toList();
        ServerRun run = simulation.serve(model -> server.start(context, model, units));
        context.println("simulating " + simulation.size() + " points of unit " + simulation.units() + " on "
                + run.where() + (server.writable() ? "" : ", writes refused"));
        context.flush();
        server.await(context, run);
        return ExitCode.SUCCESS.code();
    }
}
