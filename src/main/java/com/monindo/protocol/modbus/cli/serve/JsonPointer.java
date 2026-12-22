package com.monindo.protocol.modbus.cli.serve;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/** A JSON pointer (RFC 6901) in the answer of a source. */
final class JsonPointer {

    private JsonPointer() {
    }

    static boolean valid(String pointer) {
        if (pointer.isEmpty()) {
            return true;
        }
        if (pointer.charAt(0) != '/') {
            return false;
        }
        for (int i = 0; i < pointer.length(); i++) {
            if (pointer.charAt(i) == '~' && (i + 1 >= pointer.length()
                    || pointer.charAt(i + 1) != '0' && pointer.charAt(i + 1) != '1')) {
                return false;
            }
        }
        return true;
    }

    static Optional<Object> get(Object document, String pointer) {
        Object at = document;
        if (!pointer.isEmpty()) {
            for (String raw : pointer.substring(1).split("/", -1)) {
                String token = raw.replace("~1", "/").replace("~0", "~");
                if (at instanceof Map<?, ?> m) {
                    at = m.get(token);
                } else if (at instanceof List<?> l && token.matches("0|[1-9][0-9]{0,8}")
                        && Integer.parseInt(token) < l.size()) {
                    at = l.get(Integer.parseInt(token));
                } else {
                    return Optional.empty();
                }
            }
        }
        return Optional.ofNullable(at);
    }
}
