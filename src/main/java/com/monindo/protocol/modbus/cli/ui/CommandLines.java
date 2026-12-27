package com.monindo.protocol.modbus.cli.ui;

import com.monindo.protocol.modbus.cli.output.Text;
import com.monindo.protocol.modbus.cli.ui.Operations.Arg;
import com.monindo.protocol.modbus.cli.ui.Operations.Operation;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Makes the command line of an operation from the arguments of the page. A value is never an option of its own: it is
 * in the word of its option, or after {@code --}. Beside the real line it makes the one that a person can copy, where a
 * file has the name that the person gave it.
 *
 * @param real the words to run
 * @param shown the words to show
 */
record CommandLines(List<String> real, List<String> shown) {

    /** The most values of a list. */
    static final int MAX_LIST = 1000;
    /** The longest text of an argument. */
    static final int MAX_TEXT = 1024;
    private static final Pattern PLAIN = Pattern.compile("[A-Za-z0-9_./:=,@%+-]+");

    /** Gives the files and names that the arguments point to. */
    interface Files {
        /** Copies a file of the page into the directory of the job. */
        Named file(String id, String argument);

        /** The configuration of a set of certificates. */
        Named tls(String name);

        /** The directory of a new set of certificates. */
        Named newSet(String name);

        /** A configuration of {@code serve}. */
        Named serve(long number);
    }

    /** A path, and what a person sees of it. */
    record Named(String path, String shown) {
    }

    CommandLines {
        real = List.copyOf(real);
        shown = List.copyOf(shown);
    }

    /**
     * Makes the lines.
     *
     * @throws IllegalArgumentException for an argument that the operation does not have, that is missing, or that is out
     *         of its type or bounds
     */
    static CommandLines of(Operation op, Map<String, Object> given, Files files) {
        for (String key : given.keySet()) {
            if (op.arg(key).isEmpty()) {
                throw new IllegalArgumentException("unknown argument '" + Text.oneLine(key) + "'");
            }
        }
        List<String> real = new ArrayList<>(op.command());
        List<String> shown = new ArrayList<>(op.command());
        List<Named> positional = new ArrayList<>();
        for (Arg a : op.args()) {
            Object value = given.get(a.name());
            if (value == null || value.equals("") || value instanceof List<?> l && l.isEmpty()) {
                if (a.required()) {
                    throw new IllegalArgumentException(a.label() + " is needed");
                }
                continue;
            }
            for (Named n : words(a, value, files)) {
                if (a.option() == null) {
                    positional.add(n);
                } else if (n.path().isEmpty()) {
                    real.add(a.option());
                    shown.add(a.option());
                } else {
                    real.add(a.option() + "=" + n.path());
                    shown.add(a.option() + "=" + n.shown());
                }
            }
        }
        if (!positional.isEmpty()) {
            real.add("--");
            positional.forEach(n -> real.add(n.path()));
            if (positional.stream().anyMatch(n -> n.shown().startsWith("-"))) {
                shown.add("--");
            }
            positional.forEach(n -> shown.add(n.shown()));
        }
        return new CommandLines(real, shown);
    }

    /** The words of one argument; an empty word stands for an option without a value. */
    private static List<Named> words(Arg a, Object value, Files files) {
        return switch (a.kind()) {
            case TEXT -> List.of(plain(text(a, value)));
            case CHOICE -> {
                String t = text(a, value);
                if (!a.choices().contains(t)) {
                    throw new IllegalArgumentException(a.label() + ": one of " + String.join(", ", a.choices()));
                }
                yield List.of(plain(t));
            }
            case INTEGER -> List.of(plain(Long.toString(whole(a, value))));
            case FLAG -> flag(a, value) && a != Operations.ON_LINE ? List.of(new Named("", "")) : List.of();
            case RESULT -> flag(a, value) ? List.of(plain(a.choices().get(0))) : List.of();
            case LIST -> {
                if (!(value instanceof List<?> l) || l.size() > MAX_LIST) {
                    throw new IllegalArgumentException(a.label() + ": a list of at most " + MAX_LIST + " texts");
                }
                yield l.stream().map(v -> plain(text(a, v))).toList();
            }
            case FILE -> List.of(files.file(text(a, value), a.name()));
            case TLS -> List.of(files.tls(text(a, value)));
            case SET -> List.of(files.newSet(text(a, value)));
            case SERVE -> List.of(files.serve(whole(a, value)));
        };
    }

    private static Named plain(String text) {
        return new Named(text, text);
    }

    private static boolean flag(Arg a, Object value) {
        if (value instanceof Boolean b) {
            return b;
        }
        throw new IllegalArgumentException(a.label() + ": true or false");
    }

    private static String text(Arg a, Object value) {
        if (value instanceof String s && !s.isBlank() && s.length() <= MAX_TEXT && s.indexOf('\0') < 0) {
            return s;
        }
        throw new IllegalArgumentException(a.label() + ": a text of 1 to " + MAX_TEXT + " characters");
    }

    private static long whole(Arg a, Object value) {
        long min = a.min() == null ? 0 : a.min();
        long max = a.max() == null ? Integer.MAX_VALUE : a.max();
        if (value instanceof Number && String.valueOf(value).matches("-?[0-9]{1,9}")) {
            long n = Long.parseLong(String.valueOf(value));
            if (n >= min && n <= max) {
                return n;
            }
        }
        throw new IllegalArgumentException(a.label() + ": " + min + " to " + max);
    }

    /** One line for a POSIX shell. */
    static String shell(List<String> words) {
        StringBuilder sb = new StringBuilder("modbus");
        for (String w : words) {
            sb.append(' ').append(PLAIN.matcher(w).matches() ? w : quoted(w));
        }
        return sb.toString();
    }

    private static String quoted(String word) {
        return "'" + word.replace("'", "'\\''") + "'";
    }

    /** The last part of a path, for a person. */
    static String name(Path path) {
        Path name = path.getFileName();
        return name == null ? path.toString() : name.toString();
    }
}
