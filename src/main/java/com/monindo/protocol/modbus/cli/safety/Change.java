package com.monindo.protocol.modbus.cli.safety;

import com.monindo.protocol.modbus.points.Table;
import java.math.BigDecimal;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;

/**
 * One request that changes a device, planned before it is sent: what the dry run shows, what the confirmation asks,
 * and what the audit trail records.
 *
 * @param unit the unit id
 * @param service what the request does: {@code write}, {@code mask-write}, {@code write-file}, {@code raw},
 *        {@code diagnostics}
 * @param point the name of the point, when the request writes a point of a map
 * @param table the table, for a write of items
 * @param address the address of the first item, for a write of items
 * @param before the items before the change, when they could be read; bits are 0 or 1
 * @param after the items to write
 * @param value the value in the units of the point, when it is one number
 * @param fields other parameters of the request: values of the JSON writer of the CLI
 * @param summary what the request does, in a few words, with the text already escaped
 */
public record Change(int unit, String service, Optional<String> point, Optional<Table> table, OptionalInt address,
        List<Integer> before, List<Integer> after, Optional<BigDecimal> value, Map<String, Object> fields,
        String summary) {

    /**
     * Copies the collections.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    public Change {
        Objects.requireNonNull(service, "service");
        Objects.requireNonNull(point, "point");
        Objects.requireNonNull(table, "table");
        Objects.requireNonNull(address, "address");
        Objects.requireNonNull(value, "value");
        Objects.requireNonNull(summary, "summary");
        before = List.copyOf(before);
        after = List.copyOf(after);
        fields = Collections.unmodifiableMap(new LinkedHashMap<>(fields));
    }

    /** A request that is not a write of items. */
    public static Change action(int unit, String service, Map<String, Object> fields, String summary) {
        return new Change(unit, service, Optional.empty(), Optional.empty(), OptionalInt.empty(), List.of(),
                List.of(), Optional.empty(), fields, summary);
    }
}
