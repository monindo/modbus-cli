package com.monindo.protocol.modbus.cli.command;

import com.monindo.protocol.modbus.cli.config.Durations;
import java.time.Duration;
import picocli.CommandLine.ITypeConverter;
import picocli.CommandLine.TypeConversionException;

/**
 * Reads a duration option: a number and a unit, {@code ms}, {@code s}, {@code m}, {@code h} or {@code d}; a number
 * without a unit is seconds. Each command checks the range of its own option.
 */
public final class DurationConverter implements ITypeConverter<Duration> {

    /** Called by picocli. */
    public DurationConverter() {
        // nothing to set
    }

    @Override
    public Duration convert(String value) {
        return Durations.parse(value).orElseThrow(() -> new TypeConversionException("'" + value
                + "' is not a duration: give a number and ms, s, m, h or d, such as 500ms or 10s"));
    }
}
