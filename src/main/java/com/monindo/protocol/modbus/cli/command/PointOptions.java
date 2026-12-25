package com.monindo.protocol.modbus.cli.command;

import com.monindo.protocol.modbus.cli.CliException;
import com.monindo.protocol.modbus.cli.ExitCode;
import picocli.CommandLine.Option;

/** The options that say how to read a point that is given as an address. */
final class PointOptions {

    @Option(names = "--type", paramLabel = "TYPE", description = "For an address: bool, int16, uint16, int32, uint32, "
            + "int64, uint64, float32, float64 or string. Default: bool for coils and discrete inputs, else uint16.")
    String type;

    @Option(names = "--order", paramLabel = "ORDER", description = "For an address: the word and byte order, abcd, "
            + "cdab, badc or dcba. Default: abcd.")
    String order;

    @Option(names = "--scale", paramLabel = "FACTOR", description = "For an address: value = raw * scale + offset.")
    String scale;

    @Option(names = "--offset", paramLabel = "NUMBER", description = "For an address: the offset of the value.")
    String offset;

    @Option(names = "--length", paramLabel = "N", description = "For a string address: the number of registers.")
    String length;

    @Option(names = "--count", paramLabel = "N", defaultValue = "1", description = "For an address: read this many "
            + "consecutive values of the type. Default: ${DEFAULT-VALUE}.")
    int count;

    boolean anyGiven() {
        return type != null || order != null || scale != null || offset != null || length != null;
    }

    void checkCount() {
        if (count < 1 || count > 2000) {
            throw new CliException(ExitCode.USAGE, "--count must be 1 to 2000");
        }
    }
}
