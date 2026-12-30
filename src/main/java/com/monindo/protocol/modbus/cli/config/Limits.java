package com.monindo.protocol.modbus.cli.config;

import java.time.Duration;
import java.util.List;

/**
 * The limits and defaults of the CLI. A limit that is reached is reported, never cut silently. {@link #ROWS} is what
 * {@code modbus describe} shows.
 */
public final class Limits {

    /** The shortest time to wait for an answer. */
    public static final Duration MIN_TIMEOUT = Duration.ofMillis(100);
    /** The longest time to wait for an answer. */
    public static final Duration MAX_TIMEOUT = Duration.ofSeconds(60);
    /** The default time to wait for an answer. */
    public static final Duration TIMEOUT = Duration.ofSeconds(1);
    /** The most retries of a read. */
    public static final int MAX_RETRIES = 5;
    /** The default retries of a read. */
    public static final int RETRIES = 0;
    /** The most bytes of a configuration file. */
    public static final long MAX_CONFIG_BYTES = 1 << 20;
    /** The most entries of {@code mcp.writable}. */
    public static final int MAX_GRANTS = 1000;
    /** The size at which the audit trail turns into a new file. */
    public static final long AUDIT_BYTES = 10L * 1024 * 1024;
    /** The old audit files that are kept. */
    public static final int AUDIT_FILES = 5;
    /** The most points of one command. */
    public static final int MAX_READ_POINTS = 1000;
    /** The most items of one dump. */
    public static final int MAX_DUMP = 65_536;
    /** The most units of one scan. */
    public static final int MAX_SCAN_UNITS = 256;
    /** The most requests of one scan of addresses. */
    public static final int MAX_SCAN_REQUESTS = 5000;
    /** The gap between two requests of a scan. */
    public static final Duration SCAN_PAUSE = Duration.ofMillis(20);
    /** The largest gap between two points that one read request of {@code watch} covers. */
    public static final int MERGE_GAP = 8;
    /** The most bytes of a snapshot file. */
    public static final long MAX_SNAPSHOT_BYTES = 8L << 20;
    /** The most points of a {@code serve} configuration. */
    public static final int MAX_SERVE_POINTS = 10_000;
    /** The most bytes of the output of a program, a file or an HTTP answer of a {@code serve} source. */
    public static final int SERVE_OUTPUT = 64 * 1024;
    /** The most bytes of one line of standard input of {@code serve}. */
    public static final int MAX_SERVE_LINE = 64 * 1024;

    /**
     * One row of the limits page.
     *
     * @param item what is limited
     * @param defaultValue the default
     * @param range what an option accepts, or empty
     */
    public record Row(String item, String defaultValue, String range) {
    }

    /** The limits, in the order of the reference page. */
    public static final List<Row> ROWS = List.of(
            new Row("`--timeout` (time to wait for an answer)", "1s", "100ms to 60s"),
            new Row("`--retries` (reads only; a write is sent once)", "0", "0 to 5"),
            new Row("points of one `read` or `watch`", "1000", ""),
            new Row("items of one `dump`", "as given", "1 to 65536"),
            new Row("units of one `scan units`", "1-247", "0 to 255"),
            new Row("requests of one `scan addresses`", "as needed", "at most 5000"),
            new Row("pause between two requests of a scan", "20 ms", "0 to 10 s"),
            new Row("`watch --poll`", "1s", "100ms to 1d"),
            new Row("points of one point map", "10000", ""),
            new Row("size of a configuration file", "1 MiB", ""),
            new Row("a number in a configuration file or in a checkout plan",
                    "64 characters, exponent -400 to 400", ""),
            new Row("audit trail", "10 MiB, 5 old files", ""),
            new Row("items of one `snapshot`", "as given", "1 to 65536"),
            new Row("size of a snapshot file", "8 MiB", ""),
            new Row("points of one `serve` configuration", "10000", ""),
            new Row("`serve` source `every`", "10s", "500ms to 1d"),
            new Row("`serve` `exec` timeout", "5s", "100ms to 10m"),
            new Row("`serve` `http` timeout", "10s", "100ms to 10m"),
            new Row("`serve` `on-write` timeout", "2s", "100ms to 30s"),
            new Row("programs and requests of `serve` at the same time", "4", "1 to 64"),
            new Row("output of a `serve` source, one line of standard input", "64 KiB", ""),
            new Row("clients of the metrics endpoint of `serve` at the same time, time of one client", "8, 10 s", ""),
            new Row("tasks of the page of `ui` at the same time", "8, and 50 that ended", ""),
            new Row("open pages of one `ui`", "4", ""),
            new Row("`ui --idle` (stop without an open page or a task)", "no limit", "10s to 30d"),
            new Row("last sites and devices that `ui` keeps", "8", ""),
            new Row("events of one task of the page", "10000 or 16 MiB; the oldest go", ""),
            new Row("one uploaded file, all files of the page", "8 MiB, 64 MiB", ""),
            new Row("recording of one watch of the page", "32 MiB", ""),
            new Row("wait of `ui` for the tasks to stop, at a change of the site", "2 minutes", ""),
            new Row("description of a site", "200 characters", ""),
            new Row("time to answer a change in the page, before it means no", "5 minutes", ""),
            new Row("time of one task of the page, without the servers", "24 hours", ""));

    private Limits() {
    }
}
