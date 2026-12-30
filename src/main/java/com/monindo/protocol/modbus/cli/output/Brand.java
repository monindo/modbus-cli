package com.monindo.protocol.modbus.cli.output;

import com.monindo.protocol.modbus.cli.BuildInfo;
import com.monindo.protocol.modbus.cli.json.JsonException;
import com.monindo.protocol.modbus.cli.json.JsonReader;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/**
 * The names and the colours of the product, from one file: {@code ui/brand.json}. The page, its error pages and the
 * HTML reports take them from here.
 *
 * @param json the text of the file
 * @param values the names and colours
 */
public record Brand(String json, Map<String, Object> values) {

    private static final Brand ONE = load();

    /** Copies the values. */
    public Brand {
        values = Map.copyOf(values);
    }

    /** The brand. */
    public static Brand get() {
        return ONE;
    }

    private static Brand load() {
        try (InputStream in = BuildInfo.class.getResourceAsStream("ui/brand.json")) {
            if (in == null) {
                throw new IllegalStateException("the brand file is missing from the jar");
            }
            String text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            return new Brand(text, JsonReader.readObject(text));
        } catch (IOException | JsonException e) {
            throw new IllegalStateException("the brand file cannot be read", e);
        }
    }

    /** A name, such as {@code vendor} or {@code tool}. */
    public String name(String key) {
        return String.valueOf(values.get(key));
    }

    /** A colour of the light or the dark theme. */
    public String colour(boolean dark, String key) {
        return values.get("themes") instanceof Map<?, ?> t && t.get(dark ? "dark" : "light") instanceof Map<?, ?> m
                ? String.valueOf(m.get(key)) : "";
    }

    /** The style of a page without other files: an error page, or a report. */
    public String style() {
        StringBuilder sb = new StringBuilder(1024);
        sb.append(":root{color-scheme:light dark").append(colours(false)).append("}@media (prefers-color-scheme:dark)"
                + "{:root{").append(colours(true).substring(1)).append("}}@media print{:root{")
                .append(colours(false).substring(1)).append("}}")
                .append("body{font:15px/1.5 system-ui,sans-serif;margin:0 auto;padding:2rem;max-width:60rem;"
                        + "background:var(--background);color:var(--text)}"
                        + "header{border-bottom:1px solid var(--line);padding-bottom:.75rem;margin-bottom:1.5rem}"
                        + ".company{font-weight:650;letter-spacing:.01em}.tool,footer{color:var(--muted)}"
                        + "footer{border-top:1px solid var(--line);margin-top:2rem;padding-top:.75rem;font-size:13px}"
                        + "h1{font-size:1.4rem}h2{font-size:1.1rem}table{border-collapse:collapse;width:100%;"
                        + "margin-bottom:1.5rem}th,td{border-bottom:1px solid var(--line);padding:.35rem .6rem;"
                        + "text-align:left}th{color:var(--muted);font-weight:600}");
        return sb.toString();
    }

    private String colours(boolean dark) {
        StringBuilder sb = new StringBuilder();
        for (String key : new String[] {"background", "text", "muted", "line", "accent"}) {
            sb.append(";--").append(key).append(':').append(colour(dark, key));
        }
        return sb.toString();
    }
}
