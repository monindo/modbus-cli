package com.monindo.protocol.modbus.cli.command;

import com.monindo.protocol.modbus.cli.CliException;
import com.monindo.protocol.modbus.cli.Context;
import com.monindo.protocol.modbus.cli.ExitCode;
import com.monindo.protocol.modbus.cli.config.Limits;
import com.monindo.protocol.modbus.cli.config.SecureFiles;
import com.monindo.protocol.modbus.cli.json.JsonException;
import com.monindo.protocol.modbus.cli.json.JsonReader;
import com.monindo.protocol.modbus.cli.safety.AuditTrail;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** The audit trail, read back: the old files first. */
final class Trail {

    private Trail() {
    }

    static List<Map<String, Object>> read(Context context) {
        Path newest = context.session().audit().file();
        List<Path> files = new ArrayList<>();
        for (int i = Limits.AUDIT_FILES; i >= 1; i--) {
            files.add(newest.resolveSibling("audit." + i + ".jsonl"));
        }
        files.add(newest);
        List<Map<String, Object>> lines = new ArrayList<>();
        for (Path file : files) {
            if (!Files.exists(file)) {
                continue;
            }
            try {
                for (String line : SecureFiles.read(file, 2 * Limits.AUDIT_BYTES).split("\n")) {
                    try {
                        Map<String, Object> m = JsonReader.readObject(line);
                        if (AuditTrail.SCHEMA.equals(m.get("schema"))) {
                            lines.add(m);
                        }
                    } catch (JsonException e) {
                        context.note("warning: a line of " + file + " cannot be read");
                    }
                }
            } catch (IOException e) {
                throw new CliException(ExitCode.INTERNAL, file + " cannot be read: " + SecureFiles.reason(e));
            }
        }
        return lines;
    }
}
