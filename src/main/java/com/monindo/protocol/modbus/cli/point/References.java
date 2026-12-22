package com.monindo.protocol.modbus.cli.point;

import com.monindo.protocol.modbus.cli.Ascii;
import com.monindo.protocol.modbus.points.Point;
import com.monindo.protocol.modbus.points.Table;
import java.util.Optional;
import java.util.OptionalInt;

/**
 * The forms of an address. {@code table:address} has the zero-based address of the protocol. The 5 and 6 digit form of
 * device manuals, such as {@code 40001}, has the table digit and a number that starts at 1.
 */
public final class References {

    private References() {
    }

    /**
     * A table and a zero-based address.
     *
     * @param table the table
     * @param address the address, 0 to 65535
     */
    public record Reference(Table table, int address) {
    }

    /**
     * Reads an address form.
     *
     * @param text the text
     * @return the reference, or empty when the text is not an address form (it can be a point name)
     * @throws IllegalArgumentException when the text is an address form with a number out of range
     */
    public static Optional<Reference> parse(String text) {
        int colon = text.indexOf(':');
        if (colon > 0) {
            Optional<Table> table = table(text.substring(0, colon));
            String number = text.substring(colon + 1);
            if (table.isEmpty() || !digits(number)) {
                return Optional.empty();
            }
            return Optional.of(new Reference(table.get(), inRange(number, 0, 65_535, text)));
        }
        if ((text.length() == 5 || text.length() == 6) && digits(text)) {
            for (Table t : Table.values()) {
                if (text.charAt(0) == digit(t)) {
                    return Optional.of(new Reference(t, inRange(text.substring(1), 1, 65_536, text) - 1));
                }
            }
        }
        return Optional.empty();
    }

    /** The table of a name: {@code coil}, {@code di}, {@code ir}, {@code hr}, and their long forms. */
    public static Optional<Table> table(String name) {
        return switch (Ascii.lower(name)) {
            case "c", "coil", "coils" -> Optional.of(Table.COIL);
            case "di", "discrete", "discrete-input" -> Optional.of(Table.DISCRETE_INPUT);
            case "ir", "input", "input-register" -> Optional.of(Table.INPUT_REGISTER);
            case "hr", "holding", "holding-register" -> Optional.of(Table.HOLDING_REGISTER);
            default -> Optional.empty();
        };
    }

    /** The address form of a point: {@code hr:100}. */
    public static String of(Point point) {
        return point.table().label() + ":" + point.address();
    }

    /** The unit id of a point, when it names one. */
    public static OptionalInt unit(Point point) {
        return point.unit().map(u -> OptionalInt.of(u.value())).orElse(OptionalInt.empty());
    }

    /** The most items of one write request; a table that no client writes has the limit of its kind. */
    public static int maxWrite(Table table) {
        return table.bits() ? Table.COIL.maxWrite() : Table.HOLDING_REGISTER.maxWrite();
    }

    /** The first digit of the 5 and 6 digit form of device manuals. */
    private static char digit(Table table) {
        return switch (table) {
            case COIL -> '0';
            case DISCRETE_INPUT -> '1';
            case INPUT_REGISTER -> '3';
            case HOLDING_REGISTER -> '4';
        };
    }

    private static boolean digits(String s) {
        if (s.isEmpty() || s.length() > 6) {
            return false;
        }
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) < '0' || s.charAt(i) > '9') {
                return false;
            }
        }
        return true;
    }

    private static int inRange(String number, int min, int max, String text) {
        int n = Integer.parseInt(number);
        if (n < min || n > max) {
            throw new IllegalArgumentException("address out of range: " + text);
        }
        return n;
    }
}
