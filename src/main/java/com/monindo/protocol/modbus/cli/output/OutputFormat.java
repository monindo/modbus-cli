package com.monindo.protocol.modbus.cli.output;

/** The output formats of the commands. Each command accepts some of them. */
public enum OutputFormat {
    /** Text in columns, for a person. */
    TABLE("table"),
    /** One JSON document with a versioned schema, for a program. */
    JSON("json"),
    /** One JSON document on each line, for a stream of records. */
    JSONL("jsonl"),
    /** Comma-separated values with a header line (RFC 4180), for a spreadsheet. */
    CSV("csv"),
    /** Markdown, for a page of documentation or a report. */
    MD("md");

    private final String label;

    OutputFormat(String label) {
        this.label = label;
    }

    /** The name of the format on the command line. */
    public String label() {
        return label;
    }

    /** The name of the format on the command line: picocli shows it in its messages. */
    @Override
    public String toString() {
        return label;
    }
}
