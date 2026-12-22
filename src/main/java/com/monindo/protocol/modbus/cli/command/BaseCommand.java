package com.monindo.protocol.modbus.cli.command;

import com.monindo.protocol.modbus.cli.Context;
import com.monindo.protocol.modbus.cli.json.Json;
import com.monindo.protocol.modbus.cli.output.OutputFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import picocli.CommandLine.Mixin;

/** What the commands share: the run, the help option and the JSON document. */
abstract class BaseCommand implements Callable<Integer>, Documented {

    /** The formats of a command that gives a table or JSON. */
    static final List<OutputFormat> TABLE_JSON = List.of(OutputFormat.TABLE, OutputFormat.JSON);

    final Context context;

    @Mixin
    private HelpOption help;

    private final String command;

    BaseCommand(Context context, String command) {
        this.context = context;
        this.command = command;
    }

    /** For a command that declares its own schema. */
    BaseCommand(Context context) {
        this(context, "");
    }

    @Override
    public List<OutputFormat> outputs() {
        return TABLE_JSON;
    }

    @Override
    public String schema() {
        return "modbus-cli/" + command.replace(' ', '-') + "/1";
    }

    /** The output format of this run. */
    final OutputFormat format() {
        return context.format(command, outputs());
    }

    /** A JSON document of this command, with its schema. */
    final Map<String, Object> document() {
        Map<String, Object> doc = new LinkedHashMap<>();
        doc.put("schema", schema());
        return doc;
    }

    /** Writes a JSON document. */
    final void json(Map<String, Object> doc) {
        context.println(Json.write(doc, true));
    }
}
