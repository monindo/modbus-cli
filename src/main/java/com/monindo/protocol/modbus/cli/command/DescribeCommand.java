package com.monindo.protocol.modbus.cli.command;

import com.monindo.protocol.modbus.cli.CliException;
import com.monindo.protocol.modbus.cli.Context;
import com.monindo.protocol.modbus.cli.ExitCode;
import com.monindo.protocol.modbus.cli.json.Json;
import com.monindo.protocol.modbus.cli.output.OutputFormat;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Callable;
import picocli.CommandLine.Command;
import picocli.CommandLine.Mixin;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Option;
import picocli.CommandLine.Spec;

/**
 * {@code modbus describe}: every command, its options and outputs, and the exit codes, in JSON for programs and
 * agents, or as the Markdown page of the command reference.
 */
@Command(name = "describe", description = "Describe every command, its options and outputs, the exit codes, the limits "
        + "and the short names: in JSON for programs and agents, or as the Markdown reference pages.")
public final class DescribeCommand implements Callable<Integer>, Documented {

    /** The schema of the JSON output. */
    public static final String SCHEMA = "modbus-cli/describe/1";

    private static final List<OutputFormat> OUTPUTS = List.of(OutputFormat.JSON, OutputFormat.MD);

    private final Context context;

    @Spec
    private CommandSpec spec;

    @Mixin
    private HelpOption help;

    @Option(names = "--page", paramLabel = "PAGE", defaultValue = "commands",
            description = "With --output md: the page to write: commands (the command reference) or limits. "
                    + "Default: ${DEFAULT-VALUE}.")
    private String page;

    /**
     * Makes the command.
     *
     * @param context the streams and global options of the run
     */
    public DescribeCommand(Context context) {
        this.context = Objects.requireNonNull(context, "context");
    }

    @Override
    public List<OutputFormat> outputs() {
        return OUTPUTS;
    }

    @Override
    public String schema() {
        return SCHEMA;
    }

    @Override
    public Integer call() {
        OutputFormat format = context.format("describe", OUTPUTS);
        Description.Cli cli = Description.of(spec.root());
        if (format == OutputFormat.MD) {
            context.print(switch (page) {
                case "commands" -> ReferencePage.render(cli);
                case "limits" -> ReferencePage.limits(cli);
                default -> throw new CliException(ExitCode.USAGE, "--page must be commands or limits");
            });
        } else if (!"commands".equals(page)) {
            throw new CliException(ExitCode.USAGE, "--page goes with --output md");
        } else {
            context.println(Json.write(cli.toJson(), true));
        }
        return ExitCode.SUCCESS.code();
    }
}
