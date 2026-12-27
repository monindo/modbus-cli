package com.monindo.protocol.modbus.cli.ui;

import java.io.Writer;
import java.util.function.Consumer;

/** The output of a command: its lines as they come, or its whole text at the end. Bounded. Thread-safe. */
final class Sink extends Writer {

    /** The most characters that are kept of a text, more than a result may have, so that a longer one is seen. */
    private static final int MAX = Job.MAX_RESULT + 1;
    /** The longest line. */
    private static final int MAX_LINE = 1 << 20;

    private final boolean lines;
    private final Consumer<String> line;
    private final StringBuilder text = new StringBuilder();

    Sink(boolean lines, Consumer<String> line) {
        this.lines = lines;
        this.line = line;
    }

    @Override
    public void write(char[] buffer, int offset, int length) {
        synchronized (text) {
            for (int i = offset; i < offset + length; i++) {
                char c = buffer[i];
                if (lines && c == '\n') {
                    end();
                } else if ((!lines || c != '\r') && text.length() < (lines ? MAX_LINE : MAX)) {
                    text.append(c);
                }
            }
        }
    }

    private void end() {
        String one = text.toString();
        text.setLength(0);
        line.accept(one);
    }

    /** The whole text; empty for a sink of lines. */
    String text() {
        synchronized (text) {
            return lines ? "" : text.toString();
        }
    }

    @Override
    public void flush() {
        // Nothing waits: a line goes on when it ends.
    }

    @Override
    public void close() {
        synchronized (text) {
            if (lines && !text.isEmpty()) {
                end();
            }
        }
    }
}
