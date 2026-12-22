package com.monindo.protocol.modbus.cli.serve;

import com.monindo.protocol.modbus.CoilValues;
import com.monindo.protocol.modbus.DataBytes;
import com.monindo.protocol.modbus.ExceptionCode;
import com.monindo.protocol.modbus.RegisterValues;
import com.monindo.protocol.modbus.points.Table;
import com.monindo.protocol.modbus.points.Point;
import com.monindo.protocol.modbus.server.ModbusDataException;
import com.monindo.protocol.modbus.server.ModbusDataModel;
import com.monindo.protocol.modbus.server.RequestContext;
import java.nio.charset.StandardCharsets;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.function.IntConsumer;

/**
 * The items that the server of {@code sim} and {@code serve} answers from. Only the items of points exist: a read of
 * another address gets exception 02. A client writes only items of writable points. Thread-safe.
 */
public final class DeviceImage implements ModbusDataModel {

    /** What happens when a client writes. */
    @FunctionalInterface
    public interface WriteHandler {
        /**
         * Runs before the new items are stored and before the answer.
         *
         * @throws ModbusDataException to refuse the write
         */
        void accept(int unit, Table table, int address, int[] items);
    }

    private static final class Cell {
        private int item;
        private boolean writable;
        private boolean failed;
    }

    private final Map<Integer, Map<Table, Map<Integer, Cell>>> units = new HashMap<>();
    private final SortedMap<Integer, DataBytes> identification = new TreeMap<>();
    private final Map<Integer, SortedMap<Integer, DataBytes>> unitIdentification = new HashMap<>();
    private IntConsumer beforeRead = unit -> { };
    private WriteHandler onWrite = (unit, table, address, items) -> { };

    /** Adds the items of a point, all zero. */
    public synchronized void add(int unit, Point point, boolean writable) {
        Map<Integer, Cell> cells = units.computeIfAbsent(unit, u -> new EnumMap<>(Table.class))
                .computeIfAbsent(point.table(), t -> new HashMap<>());
        for (int i = 0; i < point.length(); i++) {
            Cell c = cells.computeIfAbsent(point.address() + i, a -> new Cell());
            c.writable |= writable && point.table().writable();
        }
    }

    /** Stores the items of a point that was added. */
    public synchronized void put(int unit, Table table, int address, int[] items) {
        for (int i = 0; i < items.length; i++) {
            Cell c = cell(unit, table, address + i);
            c.item = items[i];
            c.failed = false;
        }
    }

    /** Marks the items of a point as failed: a read of them gets exception 04. */
    public synchronized void fail(int unit, Table table, int address, int length) {
        for (int i = 0; i < length; i++) {
            cell(unit, table, address + i).failed = true;
        }
    }

    /** Sets an identification object: 0 vendor name, 1 product code, 2 revision. */
    public synchronized void identification(int id, String value) {
        identification.put(id, DataBytes.of(value.getBytes(StandardCharsets.ISO_8859_1)));
    }

    /**
     * Gives one object of the device identification of one unit, in place of the common object.
     *
     * @param unit the unit id
     * @param id the object id
     * @param value the Latin-1 value
     */
    public synchronized void identification(int unit, int id, String value) {
        unitIdentification.computeIfAbsent(unit, u -> new TreeMap<>())
                .put(id, DataBytes.of(value.getBytes(StandardCharsets.ISO_8859_1)));
    }

    /**
     * The items of a range.
     *
     * @param unit the unit id
     * @param table the table
     * @param address the first address
     * @param length the number of items
     * @return the items; empty when an address is not in the image or has failed
     */
    public synchronized Optional<int[]> items(int unit, Table table, int address, int length) {
        Map<Integer, Cell> cells = units.getOrDefault(unit, Map.of()).getOrDefault(table, Map.of());
        int[] items = new int[length];
        for (int i = 0; i < length; i++) {
            Cell c = cells.get(address + i);
            if (c == null || c.failed) {
                return Optional.empty();
            }
            items[i] = c.item;
        }
        return Optional.of(items);
    }

    /** Sets what runs before each read, with the unit. */
    public void beforeRead(IntConsumer refresh) {
        this.beforeRead = refresh;
    }

    /** Sets what runs on each write of a client. */
    public void onWrite(WriteHandler handler) {
        this.onWrite = handler;
    }

    private Cell cell(int unit, Table table, int address) {
        Cell c = units.getOrDefault(unit, Map.of()).getOrDefault(table, Map.of()).get(address);
        if (c == null) {
            throw new ModbusDataException(ExceptionCode.ILLEGAL_DATA_ADDRESS);
        }
        return c;
    }

    private int[] read(RequestContext context, Table table, int address, int quantity) {
        int unit = context.unit().value();
        beforeRead.accept(unit);
        synchronized (this) {
            int[] items = new int[quantity];
            for (int i = 0; i < quantity; i++) {
                Cell c = cell(unit, table, address + i);
                if (c.failed) {
                    throw new ModbusDataException(ExceptionCode.SERVER_DEVICE_FAILURE);
                }
                items[i] = c.item;
            }
            return items;
        }
    }

    private void write(RequestContext context, Table table, int address, int[] items) {
        int unit = context.unit().value();
        synchronized (this) {
            for (int i = 0; i < items.length; i++) {
                if (!cell(unit, table, address + i).writable) {
                    throw new ModbusDataException(ExceptionCode.ILLEGAL_DATA_ADDRESS);
                }
            }
        }
        onWrite.accept(unit, table, address, items.clone());
        put(unit, table, address, items);
    }

    private static CoilValues coils(int[] items) {
        boolean[] bits = new boolean[items.length];
        for (int i = 0; i < bits.length; i++) {
            bits[i] = items[i] != 0;
        }
        return CoilValues.of(bits);
    }

    @Override
    public CoilValues readCoils(RequestContext context, int address, int quantity) {
        return coils(read(context, Table.COIL, address, quantity));
    }

    @Override
    public CoilValues readDiscreteInputs(RequestContext context, int address, int quantity) {
        return coils(read(context, Table.DISCRETE_INPUT, address, quantity));
    }

    @Override
    public RegisterValues readHoldingRegisters(RequestContext context, int address, int quantity) {
        return RegisterValues.of(read(context, Table.HOLDING_REGISTER, address, quantity));
    }

    @Override
    public RegisterValues readInputRegisters(RequestContext context, int address, int quantity) {
        return RegisterValues.of(read(context, Table.INPUT_REGISTER, address, quantity));
    }

    @Override
    public void writeCoils(RequestContext context, int address, CoilValues values) {
        int[] items = new int[values.size()];
        for (int i = 0; i < items.length; i++) {
            items[i] = values.get(i) ? 1 : 0;
        }
        write(context, Table.COIL, address, items);
    }

    @Override
    public void writeRegisters(RequestContext context, int address, RegisterValues values) {
        write(context, Table.HOLDING_REGISTER, address, values.toArray());
    }

    @Override
    public synchronized SortedMap<Integer, DataBytes> deviceIdentification(RequestContext context) {
        SortedMap<Integer, DataBytes> objects = new TreeMap<>(identification);
        objects.putAll(unitIdentification.getOrDefault(context.unit().value(), new TreeMap<>()));
        return objects;
    }
}
