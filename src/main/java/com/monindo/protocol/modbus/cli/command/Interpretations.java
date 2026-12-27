package com.monindo.protocol.modbus.cli.command;

import com.monindo.protocol.modbus.RegisterValues;
import com.monindo.protocol.modbus.WordOrder;
import com.monindo.protocol.modbus.cli.point.Codec;
import com.monindo.protocol.modbus.points.Point;
import com.monindo.protocol.modbus.points.ValueType;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The same registers as each type, in each word order: Modbus carries no types, so a person compares them to find the
 * right one.
 */
final class Interpretations {

    /** The most registers of one call. */
    static final int MAX = 1000;

    private static final List<ValueType> TYPES = List.of(ValueType.INT16, ValueType.UINT16, ValueType.INT32,
            ValueType.UINT32, ValueType.FLOAT32, ValueType.INT64, ValueType.UINT64, ValueType.FLOAT64,
            ValueType.STRING);

    private Interpretations() {
    }

    /**
     * The values that start at each register.
     *
     * @param items the registers by address; a type needs all of its registers
     * @return one map for each address: {@code address}, and {@code values}, with the type, the order, the number of
     *         registers and the value
     */
    static List<Map<String, Object>> of(Map<Integer, Integer> items) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (int address : items.keySet()) {
            List<Object> values = new ArrayList<>();
            for (ValueType type : TYPES) {
                for (WordOrder order : WordOrder.values()) {
                    // One register has no word order: only its bytes can be swapped.
                    boolean one = type == ValueType.INT16 || type == ValueType.UINT16;
                    if (one && (order == WordOrder.CDAB || order == WordOrder.DCBA)) {
                        continue;
                    }
                    add(values, items, address, type, order);
                }
            }
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("address", address);
            m.put("values", values);
            out.add(m);
        }
        return out;
    }

    private static void add(List<Object> values, Map<Integer, Integer> items, int address, ValueType type,
            WordOrder order) {
        Point.Builder b = Point.holdingRegister("@", address).type(type).wordOrder(order);
        // Two registers of text: enough to see letters.
        Point p = type == ValueType.STRING ? b.length(2).build() : b.build();
        int[] words = new int[p.length()];
        for (int i = 0; i < words.length; i++) {
            Integer word = items.get(address + i);
            if (word == null) {
                return;
            }
            words[i] = word;
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", type.label());
        m.put("order", order.name().toLowerCase(Locale.ROOT));
        m.put("registers", words.length);
        m.put("value", Codec.decode(p, RegisterValues.of(words)));
        values.add(m);
    }
}
