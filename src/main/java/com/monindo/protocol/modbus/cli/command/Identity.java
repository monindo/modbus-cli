package com.monindo.protocol.modbus.cli.command;

import com.monindo.protocol.modbus.DataBytes;
import com.monindo.protocol.modbus.DeviceIdentification;
import com.monindo.protocol.modbus.ModbusExceptionResponse;
import com.monindo.protocol.modbus.UnitId;
import com.monindo.protocol.modbus.cli.Session;
import com.monindo.protocol.modbus.client.ModbusClient;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/** What a device says about itself: function 43/14, the identification objects. */
final class Identity {

    private static final int MAX_REQUESTS = 16;
    private static final String[] NAMES = {"vendorName", "productCode", "revision", "vendorUrl", "productName",
            "modelName", "userApplicationName"};

    private Identity() {
    }

    /**
     * The identification objects, by name; empty when the device does not have the function. Texts are the device's.
     */
    static Optional<Map<String, String>> read(ModbusClient client, UnitId unit) {
        Map<String, String> objects = new LinkedHashMap<>();
        try {
            // Regular identification (code 02); a device with less answers with its basic objects.
            int next = 0;
            for (int i = 0; i < MAX_REQUESTS; i++) {
                DeviceIdentification id = Session.await(client.readDeviceIdentification(unit, 2, next));
                for (DeviceIdentification.DeviceObject o : id.objects()) {
                    objects.put(name(o.id()), text(o.value()));
                }
                if (!id.moreFollows() || id.nextObjectId() <= next) {
                    break;
                }
                next = id.nextObjectId();
            }
        } catch (ModbusExceptionResponse e) {
            if (objects.isEmpty()) {
                return Optional.empty();
            }
        }
        return Optional.of(objects);
    }

    /** The name of an object in the outputs. */
    static String name(int id) {
        return id < NAMES.length ? NAMES[id] : "object" + id;
    }

    static String text(DataBytes data) {
        return new String(data.toByteArray(), StandardCharsets.ISO_8859_1);
    }
}
