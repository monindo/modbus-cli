package com.monindo.protocol.modbus.cli.config;

import com.monindo.protocol.modbus.cli.Ascii;
import java.time.Duration;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Durations on the command line and in the files: a number and a unit, {@code ms}, {@code s}, {@code m}, {@code h} or
 * {@code d}, such as {@code 500ms}, {@code 3s} or {@code 10m}. A number without a unit is seconds.
 */
public final class Durations {

    private static final Pattern FORM = Pattern.compile("([0-9]{1,9})(ms|s|m|h|d)?");

    private Durations() {
    }

    /**
     * Reads a duration.
     *
     * @param text the text, such as {@code 3s}
     * @return the duration, or empty if the text is not a duration
     */
    public static Optional<Duration> parse(String text) {
        Matcher m = FORM.matcher(Ascii.lower(text.strip()));
        if (!m.matches()) {
            return Optional.empty();
        }
        long n = Long.parseLong(m.group(1));
        String unit = m.group(2) == null ? "s" : m.group(2);
        return Optional.of(switch (unit) {
            case "ms" -> Duration.ofMillis(n);
            case "m" -> Duration.ofMinutes(n);
            case "h" -> Duration.ofHours(n);
            case "d" -> Duration.ofDays(n);
            default -> Duration.ofSeconds(n);
        });
    }

    /**
     * Writes a duration in the shortest form that {@link #parse(String)} reads back.
     *
     * @param d the duration, not negative
     * @return the text, such as {@code 3s}
     */
    public static String format(Duration d) {
        long ms = d.toMillis();
        if (ms % 86_400_000L == 0 && ms > 0) {
            return ms / 86_400_000L + "d";
        }
        if (ms % 3_600_000L == 0 && ms > 0) {
            return ms / 3_600_000L + "h";
        }
        if (ms % 60_000L == 0 && ms > 0) {
            return ms / 60_000L + "m";
        }
        if (ms % 1000L == 0) {
            return ms / 1000L + "s";
        }
        return ms + "ms";
    }

    /**
     * Whether a duration is in a range, both ends included.
     *
     * @param d the duration
     * @param min the smallest
     * @param max the largest
     * @return {@code true} if {@code min <= d <= max}
     */
    public static boolean within(Duration d, Duration min, Duration max) {
        return d.compareTo(min) >= 0 && d.compareTo(max) <= 0;
    }
}
