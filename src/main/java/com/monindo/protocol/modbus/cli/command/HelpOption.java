package com.monindo.protocol.modbus.cli.command;

import picocli.CommandLine.Option;

/** The {@code --help} option of a command. Picocli sets it and shows the help. */
public final class HelpOption {

    @Option(names = {"-h", "--help"}, usageHelp = true, description = "Show the help of this command.")
    private boolean help;

    /** Called by picocli. */
    public HelpOption() {
        // nothing to set
    }

    /** Whether {@code --help} was given. */
    public boolean given() {
        return help;
    }
}
