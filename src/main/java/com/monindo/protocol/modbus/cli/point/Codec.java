package com.monindo.protocol.modbus.cli.point;

import com.monindo.protocol.modbus.cli.Ascii;
import com.monindo.protocol.modbus.RegisterValues;
import com.monindo.protocol.modbus.points.Point;
import com.monindo.protocol.modbus.points.PointValue;
import com.monindo.protocol.modbus.points.ValueType;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;

/**
 * The values of points as the command line has them: a {@link Boolean}, a {@link BigDecimal} or a {@link String}; a
 * floating point value that is not a finite number is its name as a string.
 */
public final class Codec {

    private Codec() {
    }

    /**
     * Decodes a register value.
     *
     * @param point the point
     * @param registers exactly the registers of the point
     * @return the value
     */
    public static Object decode(Point point, RegisterValues registers) {
        return switch (point.decode(registers)) {
            case PointValue.Bit b -> b.value();
            case PointValue.Decimal d -> d.value();
            case PointValue.Text t -> t.value();
            case PointValue.NotFinite n -> point.type() == ValueType.FLOAT32 ? Float.toString((float) n.value())
                    : Double.toString(n.value());
        };
    }

    /**
     * Reads the value of a bit from text.
     *
     * @param text {@code on}, {@code off}, {@code true}, {@code false}, {@code 1} or {@code 0}
     * @return the value
     * @throws IllegalArgumentException for another text
     */
    public static boolean bit(String text) {
        return switch (Ascii.lower(text)) {
            case "1", "on", "true" -> true;
            case "0", "off", "false" -> false;
            default -> throw new IllegalArgumentException("a bit is on, off, true, false, 1 or 0");
        };
    }

    /**
     * Encodes a register value from text.
     *
     * @param point the point
     * @param text the value in the units of the point
     * @return the registers
     * @throws IllegalArgumentException if the text is not a value of the type, or the type cannot hold it
     */
    public static RegisterValues encode(Point point, String text) {
        if (point.type() == ValueType.STRING) {
            if (!StandardCharsets.ISO_8859_1.newEncoder().canEncode(text)) {
                throw new IllegalArgumentException("a string holds Latin-1 characters only");
            }
            return point.encode(PointValue.of(text));
        }
        BigDecimal value;
        try {
            if (text.length() > 64) {
                throw new NumberFormatException();
            }
            value = new BigDecimal(text);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("not a number", e);
        }
        if (Math.abs((long) value.scale()) > 400) {
            throw new IllegalArgumentException("the exponent is out of range");
        }
        return point.encode(PointValue.of(value));
    }
}
