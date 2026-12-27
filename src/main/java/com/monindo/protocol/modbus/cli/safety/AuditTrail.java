package com.monindo.protocol.modbus.cli.safety;

import com.monindo.protocol.modbus.cli.CliException;
import com.monindo.protocol.modbus.cli.ExitCode;
import com.monindo.protocol.modbus.cli.config.Limits;
import com.monindo.protocol.modbus.cli.config.SecureFiles;
import com.monindo.protocol.modbus.cli.json.Json;
import com.monindo.protocol.modbus.cli.output.Text;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.locks.ReentrantLock;

/**
 * The audit trail: one JSON line for each request that changes a device, in {@code <state dir>/audit.jsonl}, mode
 * 0600 in a directory 0700. At {@value Limits#AUDIT_BYTES} bytes the file turns into {@code audit.1.jsonl}, and
 * {@value Limits#AUDIT_FILES} old files are kept. A line never holds a password, a key or another secret. A write that
 * fails stops the command (exit code 1). Not thread-safe.
 */
public final class AuditTrail {

    /** The schema of each line. */
    public static final String SCHEMA = "modbus-cli/audit/1";
    /** The file name. */
    public static final String FILE = "audit.jsonl";

    /** One lock for the process: two jobs of the page must not turn the file at the same time. */
    private static final ReentrantLock WRITING = new ReentrantLock();

    private final Path dir;
    private final String session;
    private final Clock clock;
    private boolean opened;

    /**
     * The audit trail of a state directory.
     *
     * @param dir the state directory
     * @param session the random identifier of the run
     * @param clock the clock of the {@code time} field
     */
    public AuditTrail(Path dir, String session, Clock clock) {
        this.dir = Objects.requireNonNull(dir, "dir");
        this.session = Objects.requireNonNull(session, "session");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /** The file of the audit trail. */
    public Path file() {
        return dir.resolve(FILE);
    }

    /**
     * Makes sure that the trail can be written, before the first change is sent.
     *
     * @throws CliException with {@link ExitCode#INTERNAL} if the directory or the file cannot be made
     */
    public void open() {
        if (opened) {
            return;
        }
        try {
            SecureFiles.directories(dir);
            if (!Files.exists(file())) {
                create();
            }
            if (!Files.isWritable(file())) {
                throw new IOException("the file is not writable");
            }
        } catch (IOException e) {
            throw new CliException(ExitCode.INTERNAL, "the audit trail " + file() + " cannot be written, so nothing "
                    + "was sent: " + Text.oneLine(e.getMessage()));
        }
        opened = true;
    }

    /**
     * Writes one line.
     *
     * @param fields the fields of the request, after {@code schema}, {@code time} and {@code session}: values of the
     *        CLI's JSON writer
     * @throws IOException if the line cannot be written
     */
    public void record(Map<String, Object> fields) throws IOException {
        Map<String, Object> line = new LinkedHashMap<>();
        line.put("schema", SCHEMA);
        line.put("time", clock.instant().toString());
        line.put("session", session);
        line.putAll(fields);
        byte[] bytes = (Json.write(line, false) + "\n").getBytes(StandardCharsets.UTF_8);
        WRITING.lock();
        try {
            store(bytes);
        } finally {
            WRITING.unlock();
        }
    }

    private void store(byte[] bytes) throws IOException {
        SecureFiles.directories(dir);
        if (Files.exists(file()) && Files.size(file()) + bytes.length > Limits.AUDIT_BYTES) {
            rotate();
        }
        try (FileChannel ch = FileChannel.open(file(), Set.of(StandardOpenOption.CREATE, StandardOpenOption.APPEND,
                StandardOpenOption.WRITE), SecureFiles.fileAttributes(dir))) {
            ByteBuffer b = ByteBuffer.wrap(bytes);
            while (b.hasRemaining()) {
                ch.write(b);
            }
            ch.force(false);
        }
    }

    private void create() throws IOException {
        try {
            Files.createFile(file(), SecureFiles.fileAttributes(dir));
        } catch (FileAlreadyExistsException e) {
            // Another command made it at the same time.
        }
    }

    private void rotate() throws IOException {
        Files.deleteIfExists(dir.resolve("audit." + Limits.AUDIT_FILES + ".jsonl"));
        for (int i = Limits.AUDIT_FILES - 1; i >= 1; i--) {
            Path from = dir.resolve("audit." + i + ".jsonl");
            if (Files.exists(from)) {
                Files.move(from, dir.resolve("audit." + (i + 1) + ".jsonl"), StandardCopyOption.REPLACE_EXISTING);
            }
        }
        Files.move(file(), dir.resolve("audit.1.jsonl"), StandardCopyOption.REPLACE_EXISTING);
    }
}
