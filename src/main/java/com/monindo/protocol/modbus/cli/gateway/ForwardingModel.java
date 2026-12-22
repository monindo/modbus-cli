package com.monindo.protocol.modbus.cli.gateway;

import com.monindo.protocol.modbus.CoilValues;
import com.monindo.protocol.modbus.DataBytes;
import com.monindo.protocol.modbus.DeviceIdentification;
import com.monindo.protocol.modbus.ExceptionCode;
import com.monindo.protocol.modbus.FileRecord;
import com.monindo.protocol.modbus.FileReference;
import com.monindo.protocol.modbus.FunctionCode;
import com.monindo.protocol.modbus.ModbusException;
import com.monindo.protocol.modbus.ModbusExceptionResponse;
import com.monindo.protocol.modbus.ModbusTimeoutException;
import com.monindo.protocol.modbus.RegisterValues;
import com.monindo.protocol.modbus.UnitId;
import com.monindo.protocol.modbus.cli.Session;
import com.monindo.protocol.modbus.client.ModbusClient;
import com.monindo.protocol.modbus.server.ModbusDataException;
import com.monindo.protocol.modbus.server.ModbusDataModel;
import com.monindo.protocol.modbus.server.RequestContext;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.concurrent.CompletionStage;
import java.util.function.Supplier;

/**
 * A data model that asks another device: each request of a client goes to the same unit id of the target, once. An
 * exception of the target comes back with its code; no answer is exception 11, a lost connection is exception 10.
 * Thread-safe.
 */
public final class ForwardingModel implements ModbusDataModel {

    /** Records a write that the gateway forwarded. */
    public interface Writes {
        /**
         * Sends a write and records it.
         *
         * @param context the request of the client
         * @param address the first address, or -1
         * @param sent the items or the parameters, for the record
         * @param send sends the request to the target
         * @throws ModbusException the failure of the request
         */
        void forward(RequestContext context, int address, List<Integer> sent, Runnable send);
    }

    private final ModbusClient client;
    private final Writes writes;

    /**
     * A model.
     *
     * @param client the client of the target, connected
     * @param writes records each write
     */
    public ForwardingModel(ModbusClient client, Writes writes) {
        this.client = Objects.requireNonNull(client, "client");
        this.writes = Objects.requireNonNull(writes, "writes");
    }

    private static <T> T ask(Supplier<CompletionStage<T>> request) {
        try {
            return Session.await(request.get());
        } catch (ModbusExceptionResponse e) {
            throw new ModbusDataException(e.exceptionCode());
        } catch (ModbusTimeoutException e) {
            throw new ModbusDataException(ExceptionCode.GATEWAY_TARGET_DEVICE_FAILED_TO_RESPOND);
        } catch (ModbusException e) {
            throw new ModbusDataException(ExceptionCode.GATEWAY_PATH_UNAVAILABLE);
        }
    }

    private static List<Integer> items(RegisterValues values) {
        List<Integer> items = new ArrayList<>();
        for (int i = 0; i < values.size(); i++) {
            items.add(values.get(i));
        }
        return items;
    }

    private void write(RequestContext c, int address, List<Integer> sent, Supplier<CompletionStage<Void>> request) {
        writes.forward(c, address, sent, () -> ask(request));
    }

    @Override
    public CoilValues readCoils(RequestContext c, int address, int quantity) {
        return ask(() -> client.readCoils(c.unit(), address, quantity));
    }

    @Override
    public CoilValues readDiscreteInputs(RequestContext c, int address, int quantity) {
        return ask(() -> client.readDiscreteInputs(c.unit(), address, quantity));
    }

    @Override
    public RegisterValues readHoldingRegisters(RequestContext c, int address, int quantity) {
        return ask(() -> client.readHoldingRegisters(c.unit(), address, quantity));
    }

    @Override
    public RegisterValues readInputRegisters(RequestContext c, int address, int quantity) {
        return ask(() -> client.readInputRegisters(c.unit(), address, quantity));
    }

    @Override
    public void writeCoils(RequestContext c, int address, CoilValues values) {
        List<Integer> sent = new ArrayList<>();
        for (boolean on : values.toArray()) {
            sent.add(on ? 1 : 0);
        }
        write(c, address, sent, () -> c.function().equals(FunctionCode.WRITE_SINGLE_COIL)
                ? client.writeSingleCoil(c.unit(), address, values.get(0))
                : client.writeMultipleCoils(c.unit(), address, values));
    }

    @Override
    public void writeRegisters(RequestContext c, int address, RegisterValues values) {
        write(c, address, items(values), () -> c.function().equals(FunctionCode.WRITE_SINGLE_REGISTER)
                ? client.writeSingleRegister(c.unit(), address, values.get(0))
                : client.writeMultipleRegisters(c.unit(), address, values));
    }

    @Override
    public void maskWriteRegister(RequestContext c, int address, int andMask, int orMask) {
        write(c, address, List.of(andMask, orMask), () -> client.maskWriteRegister(c.unit(), address, andMask,
                orMask));
    }

    @Override
    public RegisterValues readWriteRegisters(RequestContext c, int readAddress, int readQuantity, int writeAddress,
            RegisterValues values) {
        RegisterValues[] read = new RegisterValues[1];
        writes.forward(c, writeAddress, items(values), () -> read[0] = ask(() -> client
                .readWriteMultipleRegisters(c.unit(), readAddress, readQuantity, writeAddress, values)));
        return read[0];
    }

    @Override
    public RegisterValues readFifoQueue(RequestContext c, int address) {
        return ask(() -> client.readFifoQueue(c.unit(), address));
    }

    @Override
    public List<RegisterValues> readFileRecords(RequestContext c, List<FileReference> references) {
        return ask(() -> client.readFileRecord(c.unit(), references));
    }

    @Override
    public void writeFileRecords(RequestContext c, List<FileRecord> records) {
        write(c, -1, records.stream().flatMap(r -> items(r.data()).stream()).toList(),
                () -> client.writeFileRecord(c.unit(), records));
    }

    @Override
    public SortedMap<Integer, DataBytes> deviceIdentification(RequestContext c) {
        // The server selects and splits: ask the target for as much as it gives.
        for (int access = 3; access >= 1; access--) {
            SortedMap<Integer, DataBytes> objects = objects(c.unit(), access);
            if (!objects.isEmpty()) {
                return objects;
            }
        }
        return new TreeMap<>();
    }

    private SortedMap<Integer, DataBytes> objects(UnitId unit, int access) {
        SortedMap<Integer, DataBytes> all = new TreeMap<>();
        int next = 0;
        for (int i = 0; i < 16; i++) {
            int from = next;
            DeviceIdentification id;
            try {
                id = Session.await(client.readDeviceIdentification(unit, access, from));
            } catch (ModbusExceptionResponse e) {
                return all;
            } catch (ModbusTimeoutException e) {
                throw new ModbusDataException(ExceptionCode.GATEWAY_TARGET_DEVICE_FAILED_TO_RESPOND);
            } catch (ModbusException e) {
                throw new ModbusDataException(ExceptionCode.GATEWAY_PATH_UNAVAILABLE);
            }
            id.objects().forEach(o -> all.put(o.id(), o.value()));
            if (!id.moreFollows() || id.nextObjectId() <= from) {
                break;
            }
            next = id.nextObjectId();
        }
        return all;
    }
}
