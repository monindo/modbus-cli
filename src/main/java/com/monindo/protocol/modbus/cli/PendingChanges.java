package com.monindo.protocol.modbus.cli;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Changes that wait for a person. A change is planned first: the command runs up to its question and sends nothing.
 * The line and the question are held under a random token, which works once and only for a limited time.
 */
public final class PendingChanges {

    /** A planned change. */
    public record Change(List<String> line, String question, Instant expires) {
        public Change {
            line = List.copyOf(line);
        }
    }

    /** What the plan of a change gave: the question, or none if the command ended before it asked. */
    public record Asked(CommandRunner.Outcome outcome, Optional<String> question) {
    }

    private final SecureRandom random = new SecureRandom();
    private final Map<String, Change> changes = new ConcurrentHashMap<>();
    private final Clock clock;
    private final Duration ttl;
    private final int max;

    public PendingChanges(Clock clock, Duration ttl, int max) {
        this.clock = clock;
        this.ttl = ttl;
        this.max = max;
    }

    /** Runs a change up to its question, and refuses it there. */
    public static Asked plan(CommandRunner runner, List<String> line) {
        String[] question = new String[1];
        CommandRunner.Outcome outcome = runner.change(line, q -> {
            question[0] = q;
            return Optional.of(false);
        });
        return new Asked(outcome, Optional.ofNullable(question[0]));
    }

    /** Whether no more changes can wait. */
    public boolean full() {
        expire();
        return changes.size() >= max;
    }

    /** Holds a change and gives its token. */
    public String hold(List<String> line, String question) {
        byte[] bytes = new byte[16];
        random.nextBytes(bytes);
        String token = HexFormat.of().formatHex(bytes);
        changes.put(token, new Change(line, question, clock.instant().plus(ttl)));
        return token;
    }

    /** Removes and gives the change of a token; empty if the token is unknown, used or expired. */
    public Optional<Change> take(Object token) {
        expire();
        return token instanceof String s ? Optional.ofNullable(changes.remove(s)) : Optional.empty();
    }

    private void expire() {
        Instant now = clock.instant();
        changes.values().removeIf(c -> c.expires().isBefore(now));
    }
}
