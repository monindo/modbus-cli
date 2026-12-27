package com.monindo.protocol.modbus.cli.command;

import static org.assertj.core.api.Assertions.assertThat;

import com.monindo.protocol.modbus.client.ModbusClient;
import com.monindo.protocol.modbus.client.ModbusUnit;
import com.monindo.protocol.modbus.client.UnitOptions;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;

/** Each operation and option of the client has a check, or a written reason to have none. */
class ProbeCoverageTest {

    private static final List<Map<String, String>> TABLES = List.of(ProbeCoverage.READ, ProbeCoverage.REVERSIBLE,
            ProbeCoverage.EXCLUDED, ProbeCoverage.LOCAL);

    @Test
    void eachMethodOfTheClientIsInOneTable() {
        Set<String> methods = new TreeSet<>();
        for (Class<?> c : List.of(ModbusClient.class, ModbusUnit.class, ModbusClient.Builder.class,
                UnitOptions.Builder.class)) {
            for (Method m : c.getDeclaredMethods()) {
                if (Modifier.isPublic(m.getModifiers()) && !m.isSynthetic() && !m.getName().equals("toString")) {
                    methods.add(m.getName());
                }
            }
        }
        for (String m : methods) {
            assertThat(TABLES.stream().filter(t -> t.containsKey(m)).count())
                    .as(m + ": give it a check in ProbeCoverage, or a reason to have none").isEqualTo(1);
        }
        for (Map<String, String> t : TABLES) {
            assertThat(methods).containsAll(t.keySet());
        }
    }
}
