package com.monindo.protocol.modbus.cli.command;

import com.monindo.protocol.modbus.cli.CliException;
import com.monindo.protocol.modbus.cli.ExitCode;
import com.monindo.protocol.modbus.cli.output.Text;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;

/** A list of numbers and ranges, such as {@code 1-10,20}. */
final class Ranges {

    private Ranges() {
    }

    static List<Integer> parse(String text, int min, int max, String option) {
        TreeSet<Integer> numbers = new TreeSet<>();
        for (String part : text.split(",", 300)) {
            int dash = part.indexOf('-');
            try {
                int from = Integer.parseInt(dash < 0 ? part.strip() : part.substring(0, dash).strip());
                int to = dash < 0 ? from : Integer.parseInt(part.substring(dash + 1).strip());
                if (from < min || to > max || from > to) {
                    throw new NumberFormatException();
                }
                for (int i = from; i <= to; i++) {
                    numbers.add(i);
                }
            } catch (NumberFormatException e) {
                throw new CliException(ExitCode.USAGE, option + ": numbers and ranges from " + min + " to " + max
                        + ", such as 1-10,20, but was '" + Text.escape(text) + "'");
            }
        }
        return new ArrayList<>(numbers);
    }
}
