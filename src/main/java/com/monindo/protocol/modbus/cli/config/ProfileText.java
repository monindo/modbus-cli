package com.monindo.protocol.modbus.cli.config;

import com.monindo.protocol.modbus.cli.CliException;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/** Changes one key in the text of a site profile, so that its comments and its other keys stay. */
public final class ProfileText {

    private ProfileText() {
    }

    /**
     * Removes a key of the first level, with its value.
     *
     * @param text the YAML text
     * @param key the key
     * @return the new text; compare it with {@link #same}
     */
    public static String without(String text, String key) {
        String marked = with(text, key, "");
        String left = marked.lines().filter(l -> !l.equals(key + ": ")).collect(Collectors.joining("\n"));
        return left.isBlank() ? "{}\n" : left + "\n";
    }

    /**
     * Gives a key of the first level another value. A key that is not there is added at the end.
     *
     * @param text the YAML text
     * @param key the key
     * @param value the value, as YAML on one line
     * @return the new text; it can be wrong for a text in another form, so compare it with {@link #same}
     */
    public static String with(String text, String key, String value) {
        List<String> lines = new ArrayList<>(text.strip().equals("{}") ? List.of() : text.lines().toList());
        String line = key + ": " + value;
        int at = -1;
        for (int i = 0; i < lines.size() && at < 0; i++) {
            if (lines.get(i).startsWith(key + ":")) {
                at = i;
            }
        }
        if (at < 0) {
            lines.add(line);
        } else {
            // The lines of the old value are indented; an empty line or a comment after it stays.
            int end = at + 1;
            for (int i = at + 1; i < lines.size() && (lines.get(i).isBlank() || lines.get(i).startsWith(" ")); i++) {
                end = lines.get(i).isBlank() ? end : i + 1;
            }
            lines.subList(at, end).clear();
            lines.add(at, line);
        }
        return String.join("\n", lines) + "\n";
    }

    /** Whether a text gives a profile, and nothing else than its content differs in the places of the messages. */
    public static boolean same(SiteProfile wanted, String name, String text) {
        SiteProfile found;
        try {
            found = SiteProfile.parse(name, text, wanted.file());
        } catch (CliException e) {
            return false;
        }
        return content(found).equals(content(wanted));
    }

    private static List<Object> content(SiteProfile p) {
        return List.of(p.target(), p.unit(), p.tls(), p.readOnly(), p.timeout(), p.retries(), p.registerWrites(),
                p.description(), p.devices(), p.points(), p.agentWrites().stream().map(g -> List.of(g.point(), g.min(), g.max())).toList());
    }
}
