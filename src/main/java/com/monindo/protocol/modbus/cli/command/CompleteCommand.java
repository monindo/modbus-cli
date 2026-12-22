package com.monindo.protocol.modbus.cli.command;

import com.monindo.protocol.modbus.cli.CliException;
import com.monindo.protocol.modbus.cli.Context;
import com.monindo.protocol.modbus.cli.ExitCode;
import com.monindo.protocol.modbus.cli.config.Dirs;
import com.monindo.protocol.modbus.cli.config.Profiles;
import com.monindo.protocol.modbus.cli.output.OutputFormat;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import picocli.CommandLine.Command;
import picocli.CommandLine.Parameters;

/**
 * {@code modbus __complete}: the words that the completion scripts offer. It reads the site profiles only, never the network, and prints only tokens of {@link Completion#TOKEN}, one on each line. It prints nothing
 * when it cannot answer.
 */
@Command(name = "__complete", hidden = true, description = "The words of the completion scripts.")
public final class CompleteCommand extends BaseCommand {

    @Parameters(index = "0", paramLabel = "KIND", description = "sites or points.")
    private String kind;

    /**
     * Makes the command.
     *
     * @param context the run
     */
    public CompleteCommand(Context context) {
        super(context);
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
        List<String> words = new ArrayList<>();
        try {
            switch (kind) {
                case "sites" -> words.addAll(new Profiles(Dirs.of(context.host())).names());
                case "points" -> Points.map(context).forEach(p -> words.add(p.name()));
                default -> {
                    // nothing to offer
                }
            }
        } catch (CliException | IOException e) {
            return ExitCode.SUCCESS.code();
        }
        for (String w : words) {
            if (Completion.TOKEN.matcher(w).matches()) {
                context.println(w);
            }
        }
        return ExitCode.SUCCESS.code();
    }
}
