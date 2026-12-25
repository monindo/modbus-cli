package com.monindo.protocol.modbus.cli.sim;

import com.monindo.protocol.modbus.cli.config.Durations;
import com.monindo.protocol.modbus.cli.config.Yaml;
import com.monindo.protocol.modbus.points.Point;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.util.Optional;

/** A value that changes with the time: a wave, a count or a toggle. */
@FunctionalInterface
public interface Generator {

    /**
     * The value.
     *
     * @param elapsed the time since the start
     * @return the text of the value, as a point of the map takes it
     */
    String value(Duration elapsed);

    /**
     * Reads the {@code wave}, {@code count} or {@code toggle} key of a point.
     *
     * @param m the point
     * @param p the point of the map
     * @return the generator; empty when the point has none of the three keys
     */
    static Optional<Generator> read(Yaml.YamlMap m, Point p) {
        Generator found = null;
        int count = 0;
        Optional<Yaml.YamlMap> wave = m.map("wave");
        if (wave.isPresent()) {
            Yaml.YamlMap w = wave.get();
            found = wave(number(w, "min"), number(w, "max"), period(w, "period"), p);
            w.noOtherKeys();
            count++;
        }
        Optional<Yaml.YamlMap> counter = m.map("count");
        if (counter.isPresent()) {
            Yaml.YamlMap c = counter.get();
            found = count(number(c, "step"), period(c, "every"), p);
            c.noOtherKeys();
            count++;
        }
        if (m.has("toggle")) {
            if (!p.table().bits()) {
                throw m.error("toggle is for a coil or a discrete input");
            }
            found = toggle(period(m, "toggle"));
            count++;
        }
        if (count > 1) {
            throw m.error("give one of wave, count and toggle");
        }
        return Optional.ofNullable(found);
    }

    private static BigDecimal number(Yaml.YamlMap m, String key) {
        try {
            return new BigDecimal(m.text(key).orElseThrow(() -> m.error(key + " is needed")));
        } catch (NumberFormatException e) {
            throw m.error(key + ": expected a number");
        }
    }

    private static Duration period(Yaml.YamlMap m, String key) {
        return m.text(key).flatMap(Durations::parse)
                .filter(d -> Durations.within(d, Duration.ofMillis(100), Duration.ofDays(1)))
                .orElseThrow(() -> m.error(key + ": a duration from 100ms to 1d"));
    }

    private static boolean integer(Point p) {
        return switch (p.type()) {
            case INT16, UINT16, INT32, UINT32, INT64, UINT64 -> true;
            case BOOL, FLOAT32, FLOAT64, STRING -> false;
        };
    }

    private static int decimals(Point p) {
        return integer(p) ? Math.max(0, p.scale().stripTrailingZeros().scale()) : 3;
    }

    /** Rounds to a value that the raw integer of the point can hold exactly. */
    private static String fit(BigDecimal value, Point p) {
        if (!integer(p)) {
            return value.setScale(decimals(p), RoundingMode.HALF_UP).toPlainString();
        }
        BigDecimal raw = value.subtract(p.offset()).divide(p.scale(), 0, RoundingMode.HALF_UP);
        return raw.multiply(p.scale()).add(p.offset()).toPlainString();
    }

    private static Generator wave(BigDecimal min, BigDecimal max, Duration period, Point p) {
        double low = min.doubleValue();
        double half = (max.doubleValue() - low) / 2;
        return elapsed -> {
            double phase = (double) (elapsed.toMillis() % period.toMillis()) / period.toMillis();
            return fit(BigDecimal.valueOf(low + half + half * Math.sin(2 * Math.PI * phase)), p);
        };
    }

    private static Generator count(BigDecimal step, Duration every, Point p) {
        return elapsed -> fit(step.multiply(BigDecimal.valueOf(elapsed.toMillis() / every.toMillis())), p);
    }

    private static Generator toggle(Duration every) {
        return elapsed -> elapsed.toMillis() / every.toMillis() % 2 == 0 ? "off" : "on";
    }
}
