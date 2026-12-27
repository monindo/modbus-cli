package com.monindo.protocol.modbus.cli.command;

import com.monindo.protocol.modbus.ExceptionCode;
import com.monindo.protocol.modbus.ModbusConnectionException;
import com.monindo.protocol.modbus.ModbusException;
import com.monindo.protocol.modbus.ModbusExceptionResponse;
import com.monindo.protocol.modbus.ModbusTimeoutException;
import com.monindo.protocol.modbus.UnitId;
import com.monindo.protocol.modbus.cli.CliException;
import com.monindo.protocol.modbus.cli.Context;
import com.monindo.protocol.modbus.cli.ExitCode;
import com.monindo.protocol.modbus.cli.config.Limits;
import com.monindo.protocol.modbus.points.Table;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** The scans: which units answer, and which addresses a unit lets a client read. Both send read requests only. */
final class Scans {

    private Scans() {
    }

    /** A unit that answered, with what it answered to a read of holding register 0. */
    record Unit(int unit, String answer) {
    }

    /** A range of addresses that can be read. */
    record Range(Table table, int from, int to) {
        int count() {
            return to - from + 1;
        }
    }

    /**
     * Reads holding register 0 of each unit. A time-out is a unit that is not there; a gateway exception (0A, 0B) is
     * a unit that the gateway cannot reach.
     */
    static List<Unit> units(Context context, List<Integer> units, Duration pause) {
        Loops loop = new Loops(context);
        List<Unit> found = new ArrayList<>();
        for (int i = 0; i < units.size(); i++) {
            if (i > 0 && !loop.pause(pause)) {
                break;
            }
            int unit = units.get(i);
            context.progress("scan", Map.of("done", i, "total", units.size(), "at", "unit " + unit, "found",
                    found.size()));
            try {
                Reads.items(context.session().client(), new UnitId(unit), Table.HOLDING_REGISTER, 0, 1);
                found.add(new Unit(unit, "value"));
            } catch (ModbusExceptionResponse e) {
                ExceptionCode code = e.exceptionCode();
                if (!code.equals(ExceptionCode.GATEWAY_PATH_UNAVAILABLE)
                        && !code.equals(ExceptionCode.GATEWAY_TARGET_DEVICE_FAILED_TO_RESPOND)) {
                    found.add(new Unit(unit, "exception " + code.value()));
                }
            } catch (ModbusTimeoutException e) {
                context.trace("unit " + unit + ": no answer");
            }
        }
        return found;
    }

    /**
     * Finds the addresses of a table that a unit lets a client read, by blocks: a block that the unit refuses is cut
     * in two until the block is one item.
     *
     * @throws CliException with {@link ExitCode#USAGE} when the range needs more than the allowed requests
     */
    static List<Range> addresses(Context context, UnitId unit, Table table, int from, int to, Duration pause,
            int[] requests) {
        Loops loop = new Loops(context);
        List<Range> ranges = new ArrayList<>();
        List<int[]> blocks = new ArrayList<>();
        for (int start = from; start <= to; start += table.maxRead()) {
            blocks.add(new int[] {start, Math.min(table.maxRead(), to - start + 1)});
        }
        java.util.Deque<int[]> queue = new java.util.ArrayDeque<>(blocks);
        while (!queue.isEmpty()) {
            if (requests[0] >= Limits.MAX_SCAN_REQUESTS) {
                context.note("warning: stopped after " + Limits.MAX_SCAN_REQUESTS + " requests, at " + table.label()
                        + ":" + queue.peek()[0] + ". Give a smaller range.");
                requests[1] = 1;
                break;
            }
            if (requests[0] > 0 && !loop.pause(pause)) {
                break;
            }
            requests[0]++;
            int[] block = queue.poll();
            context.progress("scan", Map.of("done", block[0] - from, "total", to - from + 1, "at", table.label() + ":"
                    + block[0], "requests", requests[0], "found", ranges.size()));
            Optional<ModbusException> failure = Optional.empty();
            try {
                Reads.items(context.session().client(), unit, table, block[0], block[1]);
            } catch (ModbusExceptionResponse e) {
                failure = Optional.of(e);
            } catch (ModbusConnectionException | ModbusTimeoutException e) {
                throw e;
            }
            if (failure.isEmpty()) {
                add(ranges, table, block[0], block[0] + block[1] - 1);
            } else if (((ModbusExceptionResponse) failure.get()).exceptionCode()
                    .equals(ExceptionCode.ILLEGAL_FUNCTION)) {
                break;
            } else if (block[1] > 1) {
                int half = block[1] / 2;
                queue.addFirst(new int[] {block[0] + half, block[1] - half});
                queue.addFirst(new int[] {block[0], half});
            }
        }
        return ranges;
    }

    private static void add(List<Range> ranges, Table table, int from, int to) {
        if (!ranges.isEmpty()) {
            Range last = ranges.get(ranges.size() - 1);
            if (last.to() + 1 == from) {
                ranges.set(ranges.size() - 1, new Range(table, last.from(), to));
                return;
            }
        }
        ranges.add(new Range(table, from, to));
    }
}
