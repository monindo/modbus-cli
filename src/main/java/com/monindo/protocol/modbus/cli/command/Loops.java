package com.monindo.protocol.modbus.cli.command;

import com.monindo.protocol.modbus.cli.Context;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** A wait that Ctrl+C ends. */
final class Loops {

    private final CountDownLatch stop = new CountDownLatch(1);

    Loops(Context context) {
        context.session().beforeStop(stop::countDown);
    }

    /**
     * Waits.
     *
     * @return whether the run goes on: {@code false} when the process stops or the thread is interrupted
     */
    boolean pause(Duration d) {
        try {
            return !stop.await(Math.max(0, d.toNanos()), TimeUnit.NANOSECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }
}
