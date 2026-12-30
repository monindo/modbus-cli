package com.monindo.protocol.modbus.cli.command;

import com.monindo.protocol.modbus.cli.CliException;
import com.monindo.protocol.modbus.cli.Context;
import com.monindo.protocol.modbus.cli.ExitCode;
import com.monindo.protocol.modbus.cli.config.Durations;
import com.monindo.protocol.modbus.cli.config.Limits;
import com.monindo.protocol.modbus.cli.config.SecureFiles;
import com.monindo.protocol.modbus.cli.config.Yaml;
import com.monindo.protocol.modbus.cli.output.Text;
import com.monindo.protocol.modbus.points.Point;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** The file of {@code checkout}: what to command and what to expect. */
record CheckoutPlan(Optional<String> site, List<Step> steps) {

    private static final int MAX_STEPS = 1000;

    /** One point of the checkout: a command or a read, and what to expect. */
    record Step(String name, Optional<Point> command, Optional<String> value, Point observed, Expect expect,
            Duration settle) {
    }

    /** A value with a tolerance, or a range. */
    record Expect(Optional<String> value, BigDecimal tolerance, Optional<BigDecimal> min, Optional<BigDecimal> max) {

        String describe() {
            if (value.isPresent()) {
                return value.get() + (tolerance.signum() == 0 ? "" : " ± " + tolerance.toPlainString());
            }
            return min.map(BigDecimal::toPlainString).orElse("") + " .. "
                    + max.map(BigDecimal::toPlainString).orElse("");
        }

        boolean met(Object actual) {
            if (actual instanceof Boolean on) {
                return value.isPresent() && on == com.monindo.protocol.modbus.cli.point.Codec.bit(value.get());
            }
            if (actual instanceof BigDecimal n) {
                if (value.isPresent()) {
                    try {
                        return Yaml.number(value.get()).map(v -> n.subtract(v).abs().compareTo(tolerance) <= 0)
                                .orElse(false);
                    } catch (IllegalArgumentException e) {
                        return false;
                    }
                }
                return min.map(m -> n.compareTo(m) >= 0).orElse(true) && max.map(m -> n.compareTo(m) <= 0)
                        .orElse(true);
            }
            return value.isPresent() && value.get().equals(String.valueOf(actual));
        }
    }

    static CheckoutPlan load(Context context, String file) {
        String text;
        try {
            text = SecureFiles.read(context.host().directory().resolve(file), Limits.MAX_CONFIG_BYTES);
        } catch (IOException e) {
            throw new CliException(ExitCode.USAGE, Text.escape(file) + ": cannot be read: " + SecureFiles.reason(e));
        }
        Yaml.YamlMap root = Yaml.readMap(text, file);
        Optional<String> site = root.text("site");
        Duration settle = Duration.ofSeconds(10);
        BigDecimal tolerance = BigDecimal.ZERO;
        Optional<Yaml.YamlMap> defaults = root.map("defaults");
        if (defaults.isPresent()) {
            settle = settle(defaults.get(), settle);
            tolerance = defaults.get().decimal("tolerance").orElse(tolerance);
            defaults.get().noOtherKeys();
        }
        List<Step> steps = new ArrayList<>();
        for (Yaml.YamlValue v : root.list("points")) {
            steps.add(step(context, v.map(), settle, tolerance));
        }
        root.noOtherKeys();
        if (steps.isEmpty() || steps.size() > MAX_STEPS) {
            throw root.error("a plan has 1 to " + MAX_STEPS + " points");
        }
        return new CheckoutPlan(site, steps);
    }

    private static Step step(Context context, Yaml.YamlMap m, Duration settle, BigDecimal tolerance) {
        Optional<Yaml.YamlMap> command = m.map("command");
        Optional<Yaml.YamlMap> read = m.map("read");
        if (command.isPresent() == read.isPresent()) {
            throw m.error("give command or read");
        }
        Yaml.YamlMap target = command.orElseGet(read::orElseThrow);
        Point point = point(context, target);
        Optional<String> value = Optional.empty();
        if (command.isPresent()) {
            Writes.checkWritable(point);
            value = Optional.of(target.text("value").orElseThrow(() -> target.error("value is needed")));
        }
        target.noOtherKeys();
        Point observed = point;
        Expect expect;
        Optional<Yaml.YamlMap> expected = m.map("expect");
        if (expected.isPresent()) {
            Yaml.YamlMap e = expected.get();
            if (e.has("point")) {
                observed = point(context, e);
            }
            expect = new Expect(e.text("value"), e.decimal("tolerance").orElse(tolerance), e.decimal("min"),
                    e.decimal("max"));
            if (expect.value().isPresent() == (expect.min().isPresent() || expect.max().isPresent())) {
                throw e.error("give value, or min and max");
            }
            try {
                // A value can be a text or a bit; a number is within the bounds of the files.
                expect.value().ifPresent(Yaml::number);
            } catch (IllegalArgumentException x) {
                throw e.error("value: " + x.getMessage());
            }
            e.noOtherKeys();
        } else if (value.isPresent()) {
            expect = new Expect(value, tolerance, Optional.empty(), Optional.empty());
        } else {
            throw m.error("a read needs expect");
        }
        Step step = new Step(m.text("name").orElse(point.name()), command.isPresent() ? Optional.of(point)
                : Optional.empty(), value, observed, expect, settle(m, settle));
        m.noOtherKeys();
        return step;
    }

    private static Point point(Context context, Yaml.YamlMap m) {
        String argument = m.text("point").orElseThrow(() -> m.error("point is needed"));
        PointOptions options = new PointOptions();
        options.type = m.text("type").orElse(null);
        options.order = m.text("order").orElse(null);
        options.scale = m.text("scale").orElse(null);
        return Points.one(context, argument, options);
    }

    private static Duration settle(Yaml.YamlMap m, Duration otherwise) {
        Optional<String> text = m.text("settle");
        if (text.isEmpty()) {
            return otherwise;
        }
        return Durations.parse(text.get())
                .filter(d -> Durations.within(d, Duration.ZERO, Duration.ofHours(1)))
                .orElseThrow(() -> m.error("settle: 0s to 1h"));
    }
}
