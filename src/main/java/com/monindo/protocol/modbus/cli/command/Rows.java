package com.monindo.protocol.modbus.cli.command;

import com.monindo.protocol.modbus.cli.point.References;
import com.monindo.protocol.modbus.ModbusException;
import com.monindo.protocol.modbus.cli.ExitCode;
import com.monindo.protocol.modbus.cli.output.Table;
import com.monindo.protocol.modbus.cli.output.Text;
import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** The output forms of point values. */
final class Rows {

    private Rows() {
    }

    /** The JSON form of one value. */
    static Map<String, Object> json(Reads.Value v) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("point", v.point().name());
        m.put("unit", v.unit());
        m.put("table", v.point().table().label());
        m.put("address", v.point().address());
        m.put("type", v.point().type().label());
        m.put("value", v.value());
        m.put("measure", v.point().measure().orElse(null));
        m.put("raw", v.raw().isEmpty() ? null : v.raw());
        m.put("error", v.failure().map(ModbusException::getMessage).orElse(null));
        return m;
    }

    /** The text of a value in a table. */
    static String text(Object value) {
        return switch (value) {
            case null -> "";
            case Boolean b -> b ? "on" : "off";
            case BigDecimal d -> d.toPlainString();
            default -> value.toString();
        };
    }

    /** A table of values. */
    static String table(List<Reads.Value> values) {
        Table t = new Table("POINT", "UNIT", "ADDRESS", "VALUE", "MEASURE", "ERROR");
        for (Reads.Value v : values) {
            t.row(v.point().name(), v.unit(), References.of(v.point()), text(v.value()),
                    v.point().measure().orElse(""),
                    v.failure().map(e -> Text.oneLine(e.getMessage())).orElse(""));
        }
        return t.render();
    }

    /** 0 when every read worked, 6 when some failed, the code of the first failure when all failed. */
    static int exit(List<Reads.Value> values) {
        long failed = values.stream().filter(v -> v.failure().isPresent()).count();
        if (failed == 0) {
            return ExitCode.SUCCESS.code();
        }
        if (failed < values.size()) {
            return ExitCode.PARTIAL.code();
        }
        return ExitCode.of(values.get(0).failure().orElseThrow()).code();
    }
}
