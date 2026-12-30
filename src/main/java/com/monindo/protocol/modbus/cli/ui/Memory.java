package com.monindo.protocol.modbus.cli.ui;

import com.monindo.protocol.modbus.cli.config.SecureFiles;
import com.monindo.protocol.modbus.cli.config.SiteProfile;
import com.monindo.protocol.modbus.cli.json.Json;
import com.monindo.protocol.modbus.cli.json.JsonException;
import com.monindo.protocol.modbus.cli.json.JsonReader;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * What the page keeps from one start to the next: the theme, the help panel, the interval of Live, and the last sites
 * and devices with their last place, in one private file of the state directory. It holds names and addresses, never a
 * key, a password or a value of a device: only the known keys are read and written. A file that is not valid counts as
 * empty. Not thread-safe: {@link Desk} guards it.
 */
final class Memory {

    /** The schema of the file. */
    static final String SCHEMA = "modbus-ui-memory/1";
    /** The most sites and devices that the file keeps. */
    static final int MAX_RECENT = 8;
    /** The intervals of Live. */
    static final List<String> LIVE = List.of("500ms", "1s", "2s", "5s", "10s", "30s", "1m");
    private static final long MAX_BYTES = 1 << 20;
    private static final int MAX_TEXT = 1024;
    /** A view, a tab and the name of a thing in it. */
    private static final Pattern WORD = Pattern.compile("[a-z]{1,20}");
    private static final int MAX_ITEM = 150;

    private final Path file;
    /** Why the file of the start was not read, until the page says it. */
    private String problem;

    Memory(Path state) {
        this.file = state.resolve("ui.json");
        if (Files.exists(file)) {
            try {
                parse();
            } catch (IOException | JsonException e) {
                problem = "The memory of the page is not valid: it counts as empty.";
            }
        }
    }

    Path file() {
        return file;
    }

    /** The problem of the file, one time. */
    Optional<String> problem() {
        Optional<String> found = Optional.ofNullable(problem);
        problem = null;
        return found;
    }

    /** The theme: {@code dark} or {@code light}; empty when the person chose none. */
    Optional<String> theme() {
        return Optional.ofNullable((String) read().get("theme"));
    }

    void theme(String theme) throws IOException {
        if (!isTheme(theme)) {
            throw new IllegalArgumentException("theme: dark or light");
        }
        put("theme", theme);
    }

    /** Whether the help panel is open. */
    boolean help() {
        return Boolean.TRUE.equals(read().get("help"));
    }

    void help(boolean open) throws IOException {
        put("help", open);
    }

    /** The interval of Live; empty when the person chose none. */
    Optional<String> live() {
        return Optional.ofNullable((String) read().get("live"));
    }

    void live(String interval) throws IOException {
        if (!LIVE.contains(interval)) {
            throw new IllegalArgumentException("live: one of " + String.join(", ", LIVE));
        }
        put("live", interval);
    }

    /** The name of the site that was open last. */
    Optional<String> lastSite() {
        return Optional.ofNullable((String) read().get("lastSite"));
    }

    /**
     * The last sites and devices, the newest first. Each one has a {@code name}, and a {@code site} or the
     * {@code arguments} of the device; perhaps the time {@code opened} and the {@code place}.
     */
    @SuppressWarnings("unchecked")
    List<Map<String, Object>> recent() {
        return (List<Map<String, Object>>) read().getOrDefault("recent", List.of());
    }

    /** Puts a site or a device first. Its last place stays. */
    void add(Map<String, Object> device, Instant now) throws IOException {
        Map<String, Object> entry = new LinkedHashMap<>(device);
        List<Map<String, Object>> all = new ArrayList<>(recent());
        all.stream().filter(d -> same(d, device)).map(d -> d.get("place")).filter(p -> p != null).findFirst()
                .ifPresent(p -> entry.put("place", p));
        all.removeIf(d -> same(d, device));
        entry.put("opened", now.toString());
        all.add(0, entry);
        Map<String, Object> m = read();
        if (device.get("site") != null) {
            m.put("lastSite", device.get("site"));
        }
        m.put("recent", all.subList(0, Math.min(MAX_RECENT, all.size())));
        write(m);
    }

    /** The last place in a site or a device. */
    Optional<String> place(Map<String, Object> device) {
        return recent().stream().filter(d -> same(d, device)).map(d -> (String) d.get("place"))
                .filter(p -> p != null).findFirst();
    }

    void place(Map<String, Object> device, String place) throws IOException {
        if (!isPlace(place)) {
            throw new IllegalArgumentException("place: a view, a tab and a name");
        }
        List<Map<String, Object>> all = recent();
        boolean found = false;
        for (Map<String, Object> d : all) {
            if (same(d, device) && !place.equals(d.get("place"))) {
                d.put("place", place);
                found = true;
            }
        }
        if (found) {
            put("recent", all);
        }
    }

    /** Forgets the sites and the devices. */
    void forget() throws IOException {
        Map<String, Object> m = read();
        m.remove("lastSite");
        m.remove("recent");
        write(m);
    }

    private static boolean same(Map<String, Object> a, Map<String, Object> b) {
        return a.get("site") != null ? a.get("site").equals(b.get("site"))
                : b.get("site") == null && Json.write(a.get("arguments"), false).equals(Json.write(b.get("arguments"),
                        false));
    }

    private static boolean isTheme(Object theme) {
        return "dark".equals(theme) || "light".equals(theme);
    }

    private void put(String key, Object value) throws IOException {
        Map<String, Object> m = read();
        m.put(key, value);
        write(m);
    }

    /** The content with the known keys only. */
    private Map<String, Object> read() {
        if (!Files.exists(file)) {
            return new LinkedHashMap<>();
        }
        try {
            return parse();
        } catch (IOException | JsonException e) {
            return new LinkedHashMap<>();
        }
    }

    private Map<String, Object> parse() throws IOException, JsonException {
        return checked(JsonReader.readObject(SecureFiles.read(file, MAX_BYTES)));
    }

    /** Takes what is known and valid. A file before the schema has the same keys. */
    private static Map<String, Object> checked(Map<String, Object> given) throws IOException {
        if (given.get("schema") != null && !SCHEMA.equals(given.get("schema"))) {
            throw new IOException("another schema");
        }
        Map<String, Object> m = new LinkedHashMap<>();
        if (isTheme(given.get("theme"))) {
            m.put("theme", given.get("theme"));
        }
        if (given.get("help") instanceof Boolean b) {
            m.put("help", b);
        }
        if (LIVE.contains(String.valueOf(given.get("live")))) {
            m.put("live", given.get("live"));
        }
        if (isSite(given.get("lastSite"))) {
            m.put("lastSite", given.get("lastSite"));
        }
        List<Map<String, Object>> recent = new ArrayList<>();
        if (given.get("recent") instanceof List<?> l) {
            for (Object o : l) {
                if (o instanceof Map<?, ?> d && recent.size() < MAX_RECENT) {
                    entry(d).ifPresent(recent::add);
                }
            }
        }
        m.put("recent", recent);
        return m;
    }

    private static Optional<Map<String, Object>> entry(Map<?, ?> given) {
        Map<String, Object> m = new LinkedHashMap<>();
        if (!(given.get("name") instanceof String name) || name.length() > MAX_TEXT) {
            return Optional.empty();
        }
        m.put("name", name);
        if (isSite(given.get("site"))) {
            m.put("site", given.get("site"));
        } else if (given.get("arguments") instanceof Map<?, ?> a) {
            m.put("arguments", arguments(a));
        } else {
            return Optional.empty();
        }
        if (given.get("opened") instanceof String t && isTime(t)) {
            m.put("opened", t);
        }
        if (given.get("place") instanceof String p && isPlace(p)) {
            m.put("place", p);
        }
        return Optional.of(m);
    }

    /** The arguments of a device: the ones that the page can give, and nothing else. */
    private static Map<String, Object> arguments(Map<?, ?> given) {
        Map<String, Object> m = new LinkedHashMap<>();
        given.forEach((k, v) -> {
            if (Operations.CONNECT.arg(String.valueOf(k)).isPresent() && (v instanceof Number || v instanceof Boolean
                    || v instanceof String s && s.length() <= MAX_TEXT)) {
                m.put(String.valueOf(k), v);
            }
        });
        return m;
    }

    private static boolean isPlace(String text) {
        String[] parts = text.split("/", 3);
        return WORD.matcher(parts[0]).matches() && (parts.length < 2 || WORD.matcher(parts[1]).matches())
                && (parts.length < 3 || !parts[2].isEmpty() && parts[2].length() <= MAX_ITEM
                && parts[2].chars().noneMatch(Character::isISOControl));
    }

    private static boolean isSite(Object name) {
        return name instanceof String s && SiteProfile.NAME.matcher(s).matches();
    }

    private static boolean isTime(String text) {
        try {
            Instant.parse(text);
            return true;
        } catch (DateTimeParseException e) {
            return false;
        }
    }

    private void write(Map<String, Object> content) throws IOException {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("schema", SCHEMA);
        m.putAll(checked(content));
        SecureFiles.write(file, Json.write(m, true) + "\n");
    }
}
