package com.monindo.protocol.modbus.cli.output;

import java.util.ArrayList;
import java.util.List;

/** The difference of two texts, line by line: {@code - } for a line removed, {@code + } for a line added. */
public final class LineDiff {

    /** The most lines of a text that the diff compares line by line; longer texts are shown whole. */
    public static final int MAX_LINES = 2000;

    private LineDiff() {
    }

    /**
     * The lines that differ, with two lines of context: the longest common subsequence.
     *
     * @param before the old text
     * @param after the new text
     * @return the lines of the difference, empty when the texts are equal
     */
    public static List<String> diff(String before, String after) {
        List<String> a = before.lines().toList();
        List<String> b = after.lines().toList();
        if (a.equals(b)) {
            return List.of();
        }
        if (a.size() > MAX_LINES || b.size() > MAX_LINES) {
            List<String> out = new ArrayList<>();
            a.forEach(l -> out.add("- " + l));
            b.forEach(l -> out.add("+ " + l));
            return out;
        }
        int[][] lcs = new int[a.size() + 1][b.size() + 1];
        for (int i = a.size() - 1; i >= 0; i--) {
            for (int j = b.size() - 1; j >= 0; j--) {
                lcs[i][j] = a.get(i).equals(b.get(j)) ? lcs[i + 1][j + 1] + 1 : Math.max(lcs[i + 1][j], lcs[i][j + 1]);
            }
        }
        List<String> all = new ArrayList<>();
        int i = 0;
        int j = 0;
        while (i < a.size() || j < b.size()) {
            if (i < a.size() && j < b.size() && a.get(i).equals(b.get(j))) {
                all.add("  " + a.get(i));
                i++;
                j++;
            } else if (i < a.size() && (j == b.size() || lcs[i + 1][j] >= lcs[i][j + 1])) {
                all.add("- " + a.get(i));
                i++;
            } else {
                all.add("+ " + b.get(j));
                j++;
            }
        }
        List<String> out = new ArrayList<>();
        for (int k = 0; k < all.size(); k++) {
            boolean near = false;
            for (int d = -2; d <= 2 && !near; d++) {
                int x = k + d;
                near = x >= 0 && x < all.size() && !all.get(x).startsWith("  ");
            }
            if (near) {
                out.add(all.get(k));
            }
        }
        return out;
    }
}
