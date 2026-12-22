package com.monindo.protocol.modbus.cli.output;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/**
 * Comma-separated values (RFC 4180): a field with a comma, a quote, a line break or a leading or trailing space is
 * quoted, and its quotes are doubled. Lines end with CRLF, as the RFC asks.
 *
 * <p>A spreadsheet can run a field as a formula. So a field that starts with {@code =}, {@code +}, {@code -},
 * {@code @}, a tab or a carriage return gets a {@code '} in front, unless it is a number.
 */
public final class Csv {

    private Csv() {
    }

    /**
     * One line.
     *
     * @param fields the fields; {@code null} is an empty field
     * @return the line, with CRLF
     */
    public static String line(List<?> fields) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < fields.size(); i++) {
            if (i > 0) {
                sb.append(',');
            }
            Object f = fields.get(i);
            sb.append(field(f == null ? "" : f.toString()));
        }
        return sb.append("\r\n").toString();
    }

    /**
     * The text that a spreadsheet does not run as a formula.
     *
     * @param value the text
     * @return the text, with a {@code '} in front when it could be a formula
     */
    public static String neutralise(String value) {
        if (value.isEmpty() || "=+-@\t\r".indexOf(value.charAt(0)) < 0 || isNumber(value)) {
            return value;
        }
        return "'" + value;
    }

    private static boolean isNumber(String value) {
        if (value.equals("-Infinity") || value.equals("+Infinity")) {
            return true;
        }
        try {
            new BigDecimal(value);
            return true;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    /**
     * One field.
     *
     * @param value the text
     * @return the field, neutralised and quoted when it needs to be
     */
    public static String field(String text) {
        String value = neutralise(text);
        boolean quote = value.indexOf(',') >= 0 || value.indexOf('"') >= 0 || value.indexOf('\n') >= 0
                || value.indexOf('\r') >= 0 || (!value.isEmpty() && (value.charAt(0) == ' '
                || value.charAt(value.length() - 1) == ' '));
        return quote ? '"' + value.replace("\"", "\"\"") + '"' : value;
    }

    /**
     * Reads one line of comma-separated values: a field in double quotes can hold commas, and two quotes stand for
     * one.
     *
     * @param line the line, without its line break
     * @return the fields, with the spaces around an unquoted field removed
     * @throws IllegalArgumentException if a quote is not closed, or text follows a closing quote
     */
    public static List<String> parse(String line) {
        List<String> fields = new ArrayList<>();
        StringBuilder f = new StringBuilder();
        int i = 0;
        while (true) {
            while (i < line.length() && line.charAt(i) == ' ') {
                i++;
            }
            if (i < line.length() && line.charAt(i) == '"') {
                i++;
                while (true) {
                    if (i >= line.length()) {
                        throw new IllegalArgumentException("a quote is not closed");
                    }
                    char c = line.charAt(i++);
                    if (c == '"') {
                        if (i < line.length() && line.charAt(i) == '"') {
                            f.append('"');
                            i++;
                        } else {
                            break;
                        }
                    } else {
                        f.append(c);
                    }
                }
                while (i < line.length() && line.charAt(i) == ' ') {
                    i++;
                }
                if (i < line.length() && line.charAt(i) != ',') {
                    throw new IllegalArgumentException("text after a closing quote");
                }
                fields.add(f.toString());
            } else {
                int end = line.indexOf(',', i);
                String raw = end < 0 ? line.substring(i) : line.substring(i, end);
                fields.add(raw.strip());
                i = end < 0 ? line.length() : end;
            }
            f.setLength(0);
            if (i >= line.length()) {
                return fields;
            }
            i++;
        }
    }
}
