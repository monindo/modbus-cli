package com.monindo.protocol.modbus.cli.ui;

import com.monindo.protocol.modbus.cli.config.SecureFiles;
import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * The files of one run of {@code modbus ui}: uploads of the page and results of jobs, in a private directory that is
 * deleted at the end. The page knows a file by its identifier only. Thread-safe.
 */
final class Store implements AutoCloseable {

    /** The most octets of one upload. */
    static final int MAX_UPLOAD = 8 << 20;
    /** The most octets of all uploads. */
    static final long MAX_TOTAL = 64L << 20;
    /** The most files. */
    static final int MAX_FILES = 500;
    private static final int MAX_NAME = 100;

    /** A file. */
    record Entry(String id, String name, Path path, long size, int job) {

        Map<String, Object> json() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", id);
            m.put("name", name);
            m.put("size", size);
            m.put("job", job);
            return m;
        }
    }

    private final SecureRandom random = new SecureRandom();
    private final Path root;
    private final Map<String, Entry> files = new LinkedHashMap<>();
    private long uploaded;

    Store(Path parent) throws IOException {
        SecureFiles.directories(parent);
        this.root = parent.resolve("ui-" + id());
        SecureFiles.directories(root);
    }

    Path root() {
        return root;
    }

    private String id() {
        byte[] b = new byte[12];
        random.nextBytes(b);
        return HexFormat.of().formatHex(b);
    }

    /** A name without a path or a control character. */
    static String clean(String name) {
        String last = name.substring(Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\')) + 1);
        String safe = last.replaceAll("[^\\p{L}\\p{N} ._()-]", "_").strip();
        safe = safe.length() > MAX_NAME ? safe.substring(safe.length() - MAX_NAME) : safe;
        return safe.isEmpty() || safe.matches("\\.+") ? "file" : safe;
    }

    /**
     * Keeps an upload.
     *
     * @throws IllegalStateException when a limit is reached
     */
    synchronized Entry upload(String name, byte[] content) throws IOException {
        if (uploaded + content.length > MAX_TOTAL || files.size() >= MAX_FILES) {
            throw new IllegalStateException("the uploads of this session are over " + (MAX_TOTAL >> 20) + " MiB or "
                    + MAX_FILES + " files: start ui again");
        }
        String id = id();
        Path file = root.resolve(id);
        Files.createFile(file, SecureFiles.fileAttributes(root));
        Files.write(file, content, StandardOpenOption.WRITE);
        uploaded += content.length;
        Entry e = new Entry(id, clean(name), file, content.length, 0);
        files.put(id, e);
        return e;
    }

    /** Makes the directory of a job. */
    Path directory(int job) throws IOException {
        Path dir = root.resolve("job-" + job);
        SecureFiles.directories(dir);
        return dir;
    }

    /** Registers a result of a job; empty when it is not a plain file, or the store is full. */
    synchronized Optional<Entry> result(Path file, int job) throws IOException {
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) || files.size() >= MAX_FILES) {
            return Optional.empty();
        }
        Entry e = new Entry(id(), clean(CommandLines.name(file)), file, Files.size(file), job);
        files.put(e.id(), e);
        return Optional.of(e);
    }

    synchronized Optional<Entry> find(String id) {
        return Optional.ofNullable(files.get(id));
    }

    /** The files of a job. */
    synchronized List<Entry> of(int job) {
        return files.values().stream().filter(e -> job > 0 && e.job() == job).toList();
    }

    /** Forgets the files of a job and deletes its directory. */
    void forget(int job) throws IOException {
        synchronized (this) {
            files.values().removeIf(e -> e.job() == job);
        }
        delete(root.resolve("job-" + job));
    }

    private static void delete(Path dir) throws IOException {
        if (!Files.isDirectory(dir, LinkOption.NOFOLLOW_LINKS)) {
            return;
        }
        Files.walkFileTree(dir, Set.of(), Integer.MAX_VALUE, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes a) throws IOException {
                Files.delete(file);
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult postVisitDirectory(Path d, IOException e) throws IOException {
                if (e != null) {
                    throw e;
                }
                Files.delete(d);
                return FileVisitResult.CONTINUE;
            }
        });
    }

    /** Deletes every file of the run. */
    @Override
    public void close() throws IOException {
        synchronized (this) {
            files.clear();
        }
        delete(root);
    }
}
