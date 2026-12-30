package com.monindo.protocol.modbus.cli.command;

import com.monindo.protocol.modbus.cli.output.Text;
import com.monindo.protocol.modbus.cli.safety.Change;
import com.monindo.protocol.modbus.cli.safety.SafetyGate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** The output of a command that changes a device. */
final class Changes {

    private Changes() {
    }

    /** The JSON form of one change. */
    static Map<String, Object> json(Change c) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("unit", c.unit());
        m.put("service", c.service());
        m.put("point", c.point().orElse(null));
        m.put("table", c.table().map(t -> (Object) t.label()).orElse(null));
        m.put("address", c.address().isPresent() ? c.address().getAsInt() : null);
        m.put("before", c.before().isEmpty() ? null : c.before());
        m.put("items", c.after().isEmpty() ? null : c.after());
        m.put("request", c.fields().isEmpty() ? null : c.fields());
        m.put("summary", c.summary());
        return m;
    }

    /** A write that should have put a value back, and why it did not. */
    static Map<String, Object> notRestored(Change c, String why) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("target", c.table().map(t -> t.label() + ":").orElse("") + (c.address().isPresent()
                ? c.address().getAsInt() : "") + " of unit " + c.unit());
        m.put("before", c.after());
        m.put("reason", Text.oneLine(String.valueOf(why)));
        return m;
    }

    /** Writes what happened: the plan of a dry run, or the changes sent. */
    static void report(BaseCommand command, SafetyGate gate, SafetyGate.Result result, List<Change> plan) {
        boolean dryRun = result == SafetyGate.Result.DRY_RUN;
        if (command.format() == com.monindo.protocol.modbus.cli.output.OutputFormat.TABLE) {
            for (Change c : plan) {
                command.context.println((dryRun ? "would " : "done: ") + gate.describe(c));
            }
            return;
        }
        Map<String, Object> doc = command.document();
        doc.put("dryRun", dryRun);
        doc.put("changes", plan.stream().map(Changes::json).toList());
        command.json(doc);
    }
}
