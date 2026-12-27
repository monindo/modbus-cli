package com.monindo.protocol.modbus.cli;

import com.monindo.protocol.modbus.client.ModbusClient;
import java.time.Duration;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.function.Supplier;

/**
 * A serial line, or a converter to one, that several commands of this process use. They share one client, which sends
 * one request at a time. A command that needs the line alone, such as a check of the device, takes it with
 * {@link #alone}: the shared client is closed first. Thread-safe; a thread that takes the line gives it back.
 */
public final class Line implements AutoCloseable {

    private final ReentrantReadWriteLock use = new ReentrantReadWriteLock(true);
    private ModbusClient client;

    /** Uses the line with others. Waits while a command has it alone. Close the result in the same thread. */
    public Runnable share() {
        use.readLock().lock();
        return use.readLock()::unlock;
    }

    /**
     * Takes the line with others, or gives up after a time.
     *
     * @return whether the thread has the line; then {@link #leave} gives it back
     */
    public boolean share(Duration wait) throws InterruptedException {
        return use.readLock().tryLock(wait.toMillis(), TimeUnit.MILLISECONDS);
    }

    /** Gives back a line that {@link #share(Duration)} took. */
    public void leave() {
        use.readLock().unlock();
    }

    /**
     * Takes the line alone, and closes the shared client.
     *
     * @return whether the thread has the line; then {@link #end} gives it back
     */
    public boolean alone(Duration wait) throws InterruptedException {
        if (!use.writeLock().tryLock(wait.toMillis(), TimeUnit.MILLISECONDS)) {
            return false;
        }
        close();
        return true;
    }

    /** Gives back a line that {@link #alone} took. */
    public void end() {
        use.writeLock().unlock();
    }

    /** The shared client, connected; {@code open} makes a new one when there is none or its connection is lost. */
    synchronized ModbusClient client(Supplier<ModbusClient> open) {
        if (client != null && !client.isConnected()) {
            close();
        }
        if (client == null) {
            client = open.get();
            boolean connected = false;
            try {
                Session.connect(client);
                connected = true;
            } finally {
                if (!connected) {
                    close();
                }
            }
        }
        return client;
    }

    /** Closes the shared client. The next use opens a new one. */
    @Override
    public synchronized void close() {
        if (client != null) {
            client.close();
            client = null;
        }
    }
}
