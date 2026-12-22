package com.monindo.protocol.modbus.cli;

import java.util.Objects;

/** A failure that a command reports with a message and an exit code, without a stack trace. */
public final class CliException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final ExitCode exitCode;

    /**
     * Makes the failure.
     *
     * @param exitCode the exit code of the run
     * @param message the message for standard error: one line, with no secret
     */
    public CliException(ExitCode exitCode, String message) {
        super(Objects.requireNonNull(message, "message"));
        this.exitCode = Objects.requireNonNull(exitCode, "exitCode");
    }

    /** The exit code of the run. */
    public ExitCode exitCode() {
        return exitCode;
    }
}
