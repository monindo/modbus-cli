package com.monindo.protocol.modbus.cli.command;

import com.monindo.protocol.modbus.cli.output.OutputFormat;
import java.util.List;

/** What {@code modbus describe} says about a command beyond its options: its outputs. */
public interface Documented {

    /** The output formats of the command; the default follows the rule of the {@code --output} option. */
    List<OutputFormat> outputs();

    /** The schema of the JSON output, {@code modbus-cli/<command>/<n>}, or {@code null} without JSON output. */
    String schema();
}
