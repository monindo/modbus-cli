package com.monindo.protocol.modbus.cli.command;

import com.monindo.protocol.modbus.cli.BuildInfo;
import com.monindo.protocol.modbus.cli.CliException;
import com.monindo.protocol.modbus.cli.CommandRunner;
import com.monindo.protocol.modbus.cli.Context;
import com.monindo.protocol.modbus.cli.ExitCode;
import com.monindo.protocol.modbus.cli.config.SiteProfile;
import com.monindo.protocol.modbus.cli.mcp.McpServer;
import com.monindo.protocol.modbus.cli.output.OutputFormat;
import com.monindo.protocol.modbus.cli.output.Text;
import java.io.IOException;
import java.util.List;
import java.util.Optional;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;

/** {@code mcp}: the Model Context Protocol server. */
@Command(name = "mcp", description = "Serve tools to an AI agent over the Model Context Protocol, on standard input "
        + "and output. The tools only read, unless --allow-write is given. The target and the site are the options "
        + "of this command.")
public final class McpCommand extends BaseCommand {

    @Option(names = "--allow-write", description = "Also serve the tool write. It changes only the points, within "
            + "the limits, of the mcp.writable list of the site profile. Needs a site profile that is not read-only, "
            + "with the target in it.")
    private boolean allowWrite;

    @Option(names = "--validate-each-write", description = "With --allow-write: the person confirms each write in "
            + "the application of the agent before it is sent. A client that cannot ask cannot write.")
    private boolean validateEachWrite;

    public McpCommand(Context context) {
        super(context, "mcp");
    }

    @Override
    public List<OutputFormat> outputs() {
        return List.of(OutputFormat.TABLE);
    }

    @Override
    public String schema() {
        return null;
    }

    @Override
    public Integer call() {
        Optional<McpServer.Writes> writes = writes();
        CommandRunner runner = new InProcess(context, false,
                confirmer -> context.host().forAgent("mcp", confirmer));
        McpServer server = new McpServer(runner, message -> {
            context.println(message);
            context.flush();
        }, BuildInfo.load().cli(), writes, context.host().clock());
        try {
            server.run(context.host().stdin());
        } catch (IOException e) {
            throw new CliException(ExitCode.INTERNAL, "standard input cannot be read: "
                    + Text.oneLine(e.getMessage()));
        }
        return ExitCode.SUCCESS.code();
    }

    /** The write tool, when the options and the site profile allow it. */
    private Optional<McpServer.Writes> writes() {
        if (!allowWrite) {
            if (validateEachWrite) {
                throw new CliException(ExitCode.USAGE, "--validate-each-write goes with --allow-write");
            }
            return Optional.empty();
        }
        var options = context.options();
        if (options.dryRun() || options.yes()) {
            throw new CliException(ExitCode.USAGE, "--allow-write: --yes and --dry-run do not apply to mcp");
        }
        if (!options.targetKeys().isEmpty() || options.unit() != null) {
            throw new CliException(ExitCode.USAGE, "--allow-write: the target and the units come from the site "
                    + "profile: do not give them on the command line");
        }
        Optional<SiteProfile> profile = context.session().profile();
        if (profile.isEmpty() || profile.get().agentWrites().isEmpty()) {
            throw new CliException(ExitCode.USAGE, "--allow-write needs a site profile (--site) whose mcp.writable "
                    + "list names the points that an agent may write");
        }
        Optional<String> lock = context.session().readOnlyReason();
        if (lock.isPresent()) {
            throw new CliException(ExitCode.USAGE, "--allow-write: the changes are refused, because " + lock.get());
        }
        return Optional.of(new McpServer.Writes(validateEachWrite));
    }
}
