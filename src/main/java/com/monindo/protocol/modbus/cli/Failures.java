package com.monindo.protocol.modbus.cli;

import com.monindo.protocol.modbus.ModbusException;
import java.io.PrintWriter;
import picocli.CommandLine;
import picocli.CommandLine.ParameterException;
import picocli.CommandLine.ParseResult;
import picocli.CommandLine.UnmatchedArgumentException;

/** How a failed run reports on standard error, and which exit code it gives. */
final class Failures {

    private Failures() {
    }

    /** A command line that does not parse: the message, suggestions, where to find help, and a usage error. */
    static int usage(ParameterException failure, String[] args) {
        CommandLine cl = failure.getCommandLine();
        PrintWriter err = cl.getErr();
        err.println("modbus: " + failure.getMessage());
        UnmatchedArgumentException.printSuggestions(failure, err);
        err.println("Run '" + cl.getCommandSpec().qualifiedName() + " --help' to see the options.");
        err.flush();
        return ExitCode.USAGE.code();
    }

    /**
     * A command that failed: one line, with the message of a known failure, or the type and message of an unexpected
     * one (a bug).
     *
     * @return the exit code of the failure, from {@link ExitCode#of(Throwable)}
     */
    static int execution(Exception failure, CommandLine cl, ParseResult parsed) {
        PrintWriter err = cl.getErr();
        Throwable cause = ExitCode.unwrap(failure);
        ExitCode code = ExitCode.of(cause);
        if (cause instanceof CliException || cause instanceof ModbusException) {
            err.println("modbus: " + cause.getMessage());
            if (code == ExitCode.USAGE) {
                err.println("Run '" + cl.getCommandSpec().qualifiedName() + " --help' to see the options.");
            }
        } else {
            err.println("modbus: internal error: " + cause + ". Please report it, with the output of 'modbus version'.");
        }
        err.flush();
        return code.code();
    }
}
