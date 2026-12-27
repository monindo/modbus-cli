package com.monindo.protocol.modbus.cli.command;

import java.util.Map;
import java.util.TreeMap;

/**
 * What the checks of a device do with each operation and each option of the client. A test compares these tables with the
 * public methods of the client: a new one needs a check, or a reason to have none.
 */
final class ProbeCoverage {

    /** The operations that change no value, with their check in {@code probe}. */
    static final Map<String, String> READ = table(
            "readCoils", "read-coil-one",
            "readDiscreteInputs", "read-di-one",
            "readHoldingRegisters", "read-hr-one",
            "readInputRegisters", "read-ir-one",
            "read", "points",
            "readExceptionStatus", "exception-status",
            "diagnostics", "diagnostic-echo",
            "getCommEventCounter", "comm-event-counter",
            "getCommEventLog", "comm-event-log",
            "reportServerId", "report-server-id",
            "readFileRecord", "file-record",
            "readFifoQueue", "fifo-queue",
            "readDeviceIdentification", "device-identification-1");

    /** The writes that {@code probe-write} makes and takes back, with their check. */
    static final Map<String, String> REVERSIBLE = table(
            "writeSingleCoil", "write-single-coil",
            "writeMultipleCoils", "write-multiple-coils",
            "writeSingleRegister", "write-single-register",
            "writeMultipleRegisters", "write-multiple-registers",
            "maskWriteRegister", "mask-write-register",
            "readWriteMultipleRegisters", "read-write-registers");

    /** The operations and options that no check uses, with the reason. */
    static final Map<String, String> EXCLUDED = table(
            "writeFileRecord", "changes a file: a later option",
            "write", "sends functions 05, 06, 16 and 22, which have their own checks",
            "writeVerified", "sends functions 05, 06, 16 and 22, which have their own checks",
            "encapsulatedInterface", "only the vendor knows the effect",
            "custom", "only the vendor knows the effect",
            "tolerate", "the command does not relax a default of the client: the report names the tolerance",
            "maskWrite", "function 22 has its own check",
            "registerWrites", "functions 06 and 16 have their own checks, and the report gives the setting",
            "silenceBeforeRequest", "the command has no option for it",
            "localEcho", "the command has no option for it",
            "frameSilence", "the command has no option for it",
            "asciiCharacterTimeout", "the command has no option for it",
            "turnaroundDelay", "for broadcasts, which reach devices that nobody chose",
            "autoReconnect", "off: a lost connection is part of the result");

    /** The operations and options that send no request of their own, or that each run uses. */
    static final Map<String, String> LOCAL = table(
            "tcp", "makes the client",
            "serial", "makes the client",
            "build", "makes the client",
            "connect", "used by each run",
            "close", "used by each run",
            "isConnected", "state of the client",
            "statistics", "state of the client",
            "unit", "view of the client",
            "id", "view of the client",
            "await", "waits for a result",
            "tls", "from the target",
            "requestTimeout", "from --timeout",
            "connectTimeout", "from --timeout",
            "responseTimeout", "part of the time limit",
            "readRetries", "from --retries",
            "anomalyReports", "on for each run",
            "listener", "used by each run",
            "reconnectDelay", "concerns this computer only",
            "reconnectJitter", "concerns this computer only",
            "addressResolver", "concerns this computer only",
            "maxInFlight", "a run sends one request at a time",
            "maxPendingRequests", "a run sends one request at a time",
            "callbackExecutor", "concerns this computer only",
            "scheduler", "concerns this computer only");

    private ProbeCoverage() {
    }

    private static Map<String, String> table(String... pairs) {
        Map<String, String> m = new TreeMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            m.put(pairs[i], pairs[i + 1]);
        }
        return Map.copyOf(m);
    }
}
