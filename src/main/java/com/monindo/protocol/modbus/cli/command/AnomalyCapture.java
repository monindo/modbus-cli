package com.monindo.protocol.modbus.cli.command;

import com.monindo.protocol.modbus.cli.json.JsonException;
import com.monindo.protocol.modbus.cli.json.JsonReader;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

/**
 * Collects the anomaly reports that the client logs while a command runs, to put them in the report of that command.
 * Each one is a line on the logger {@value #LOGGER}: a sentence, then the report as JSON. Thread-safe;
 * {@link #close()} puts the logger back.
 */
final class AnomalyCapture implements AutoCloseable {

    /** The logger of the anomaly reports of the libraries. */
    static final String LOGGER = "com.monindo.protocol.modbus.anomaly";
    /** The most reports kept. */
    static final int MAX_REPORTS = 8;
    private static final int MAX_LINE = 256 * 1024;
    private static final String START = "{\"schema\":\"modbus-anomaly/1\"";

    private final Logger logger = Logger.getLogger(LOGGER);
    private final boolean parents = logger.getUseParentHandlers();
    private final List<Handler> removed = new ArrayList<>();
    private final Map<String, Map<String, Object>> reports = new LinkedHashMap<>();
    private final Handler handler = new Handler() {
        @Override
        public void publish(LogRecord r) {
            take(r.getMessage());
        }

        @Override
        public void flush() {
            // nothing is buffered
        }

        @Override
        public void close() {
            // nothing to close
        }
    };

    /**
     * Starts the collection.
     *
     * @param echo whether the lines also go where they went before (standard error), as {@code --anomaly-reports} asks
     */
    AnomalyCapture(boolean echo) {
        handler.setLevel(Level.ALL);
        if (!echo) {
            for (Handler h : logger.getHandlers()) {
                logger.removeHandler(h);
                removed.add(h);
            }
            logger.setUseParentHandlers(false);
        }
        logger.addHandler(handler);
    }

    private void take(String line) {
        int start = line == null || line.length() > MAX_LINE ? -1 : line.indexOf(START);
        if (start < 0) {
            return;
        }
        Map<String, Object> report;
        try {
            report = JsonReader.readObject(line.substring(start));
        } catch (JsonException e) {
            return;
        }
        if (report.get("id") instanceof String id) {
            synchronized (reports) {
                if (reports.size() < MAX_REPORTS) {
                    reports.putIfAbsent(id, report);
                    reports.notifyAll();
                }
            }
        }
    }

    /**
     * Waits until the named reports are collected, at most a bounded time, then gives those reports. A report that no
     * event of the client named belongs to another command of this process.
     *
     * @param ids the identifiers that the events of the client named
     * @param max the longest wait
     * @return the reports, in the order of collection; at most {@value #MAX_REPORTS}
     */
    List<Map<String, Object>> await(Set<String> ids, Duration max) {
        long end = System.nanoTime() + max.toNanos();
        synchronized (reports) {
            while (!reports.keySet().containsAll(ids) && reports.size() < MAX_REPORTS) {
                long left = (end - System.nanoTime()) / 1_000_000;
                if (left <= 0) {
                    break;
                }
                try {
                    reports.wait(left);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
            return reports.entrySet().stream().filter(e -> ids.contains(e.getKey())).map(Map.Entry::getValue).toList();
        }
    }

    @Override
    public void close() {
        logger.removeHandler(handler);
        removed.forEach(logger::addHandler);
        logger.setUseParentHandlers(parents);
    }
}
