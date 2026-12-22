package com.monindo.protocol.modbus.cli;

import com.monindo.protocol.modbus.DecodeException;
import com.monindo.protocol.modbus.ModbusConnectionException;
import com.monindo.protocol.modbus.ModbusExceptionResponse;
import com.monindo.protocol.modbus.ModbusProtocolException;
import com.monindo.protocol.modbus.ModbusTimeoutException;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;

/** The exit codes of the CLI. They are stable: a script can test them. */
public enum ExitCode {
    /** The command did what it was asked. */
    SUCCESS(0, "success"),
    /** A fault of the CLI or of the host: a bug, a socket that cannot open, a file that cannot be written. */
    INTERNAL(1, "internal error"),
    /** The command line is wrong. */
    USAGE(2, "usage error: unknown option, bad value, options that do not go together"),
    /** The device did not answer. */
    NO_ANSWER(3, "no answer: no connection, timeout"),
    /** The device answered, with a failure. */
    DEVICE_ERROR(4, "the device answered with an exception response, or with a frame that is not valid"),
    /** A safety rule stopped the command before it sent anything. */
    REFUSED(5, "refused by a safety rule: read-only, not confirmed, not allowed by the profile"),
    /** Some points failed; the output has the others. */
    PARTIAL(6, "partial result: some points failed, the others are in the output"),
    /** Ctrl+C. The Java runtime gives this code. */
    INTERRUPTED(130, "stopped by SIGINT (Ctrl+C)"),
    /** A termination request. The Java runtime gives this code. */
    TERMINATED(143, "stopped by SIGTERM");

    private static final int MAX_CAUSES = 16;

    private final int code;
    private final String meaning;

    ExitCode(int code, String meaning) {
        this.code = code;
        this.meaning = meaning;
    }

    /** The number that the process returns. */
    public int code() {
        return code;
    }

    /** What the code means, in one line. */
    public String meaning() {
        return meaning;
    }

    /**
     * The exit code of a failure. A {@link CliException} gives its own code; each library exception gives the code of
     * its kind; anything else is an internal error.
     *
     * @param failure the failure, possibly wrapped in a {@link CompletionException} or an {@link ExecutionException}
     * @return the exit code
     */
    public static ExitCode of(Throwable failure) {
        Throwable cause = unwrap(failure);
        if (cause instanceof CliException e) {
            return e.exitCode();
        }
        if (cause instanceof ModbusTimeoutException || cause instanceof ModbusConnectionException) {
            return NO_ANSWER;
        }
        if (cause instanceof ModbusExceptionResponse || cause instanceof ModbusProtocolException
                || cause instanceof DecodeException) {
            return DEVICE_ERROR;
        }
        return INTERNAL;
    }

    /** The cause in a {@link CompletionException} or an {@link ExecutionException}, to a bounded depth. */
    static Throwable unwrap(Throwable failure) {
        Throwable t = failure;
        for (int i = 0; i < MAX_CAUSES && (t instanceof CompletionException || t instanceof ExecutionException)
                && t.getCause() != null; i++) {
            t = t.getCause();
        }
        return t;
    }
}
