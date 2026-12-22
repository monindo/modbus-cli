package com.monindo.protocol.modbus.cli;

import com.monindo.protocol.modbus.cli.safety.Confirmer;
import java.util.List;

/** Runs command lines of this tool for a server that lives in it: the MCP server and the web explorer. */
public interface CommandRunner {

    /** The exit code and the two outputs of a command. */
    record Outcome(int code, String out, String err) {
    }

    /** Runs a command that changes nothing. */
    Outcome run(List<String> line);

    /** Runs a command that changes a device, after the confirmer agrees. */
    Outcome change(List<String> line, Confirmer confirmer);
}
