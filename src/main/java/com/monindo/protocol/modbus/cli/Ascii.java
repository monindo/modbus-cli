package com.monindo.protocol.modbus.cli;

/**
 * Letter case for ASCII letters only. The names of the CLI and of the standard are ASCII. Other characters keep
 * their case, so a text never matches through a Unicode case rule, and the result does not change with the locale.
 */
public final class Ascii {

    private Ascii() {
    }

    /**
     * The text with the ASCII letters {@code A} to {@code Z} in lower case.
     *
     * @param text the text
     * @return the text, changed only in its ASCII capital letters
     */
    public static String lower(String text) {
        StringBuilder b = null;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c >= 'A' && c <= 'Z') {
                if (b == null) {
                    b = new StringBuilder(text);
                }
                b.setCharAt(i, (char) (c + ('a' - 'A')));
            }
        }
        return b == null ? text : b.toString();
    }

    /**
     * Whether two texts are equal when the case of ASCII letters is ignored.
     *
     * @param a a text
     * @param b another text
     * @return {@code true} if the texts differ only in the case of ASCII letters
     */
    public static boolean equalsIgnoreCase(String a, String b) {
        return a.length() == b.length() && lower(a).equals(lower(b));
    }
}
