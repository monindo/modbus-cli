package com.monindo.protocol.modbus.cli.ui;

import com.monindo.protocol.modbus.cli.config.SecureFiles;
import com.monindo.protocol.modbus.cli.json.Json;
import com.monindo.protocol.modbus.cli.json.JsonException;
import com.monindo.protocol.modbus.cli.json.JsonReader;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * What the page keeps from one start to the next: the theme and the last devices, in one private file of the state
 * directory. It holds addresses and names, never a key. A file that is not valid counts as empty.
 */
final class Memory {

    /** The most devices that the file keeps. */
    static final int MAX_RECENT = 8;
    private static final long MAX_BYTES = 1 << 20;

    private final Path file;

    Memory(Path state) {
        this.file = state.resolve("ui.json");
    }

    /** The theme: {@code dark} or {@code light}; empty when the person chose none. */
    Optional<String> theme() {
        return Optional.ofNullable(read().get("theme")).map(String::valueOf)
                .filter(t -> t.equals("dark") || t.equals("light"));
    }

    void theme(String theme) throws IOException {
        if (!theme.equals("dark") && !theme.equals("light")) {
            throw new IllegalArgumentException("theme: dark or light");
        }
        write(theme, recent());
    }

    /**
     * The last devices, the newest first. Each one has a {@code name}, and a {@code site} or the {@code arguments} of
     * the device.
     */
    List<Map<String, Object>> recent() {
        List<Map<String, Object>> found = new ArrayList<>();
        if (read().get("recent") instanceof List<?> l) {
            for (Object o : l) {
                if (o instanceof Map<?, ?> m && m.get("name") instanceof String && found.size() < MAX_RECENT
                        && (m.get("site") instanceof String || m.get("arguments") instanceof Map<?, ?>)) {
                    Map<String, Object> entry = new LinkedHashMap<>();
                    m.forEach((k, v) -> entry.put(String.valueOf(k), v));
                    found.add(entry);
                }
            }
        }
        return found;
    }

    /** Puts a device first. */
    void add(Map<String, Object> device) throws IOException {
        List<Map<String, Object>> all = recent();
        String text = Json.write(device, false);
        all.removeIf(d -> Json.write(d, false).equals(text));
        all.add(0, device);
        write(theme().orElse(null), all.subList(0, Math.min(MAX_RECENT, all.size())));
    }

    /** Forgets the devices. */
    void forget() throws IOException {
        write(theme().orElse(null), List.of());
    }

    private Map<String, Object> read() {
        if (!Files.exists(file)) {
            return Map.of();
        }
        try {
            return JsonReader.readObject(SecureFiles.read(file, MAX_BYTES));
        } catch (IOException | JsonException e) {
            return Map.of();
        }
    }

    private void write(String theme, List<Map<String, Object>> recent) throws IOException {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("theme", theme);
        m.put("recent", recent);
        SecureFiles.write(file, Json.write(m, true) + "\n");
    }
}
