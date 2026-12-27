package com.monindo.protocol.modbus.cli;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** A Modbus TCP device with 100 holding registers and 100 coils, whose answers a test can change. */
final class ScriptedDevice implements AutoCloseable {

    /** What the device does with a request in place of its normal answer. */
    enum Act { NORMAL, SILENT, SILENT_BUT_DONE, LATE, DONE_AND_CLOSE, CLOSE, REFUSE, REFUSE_VALUE, WRONG_ECHO, CONFIRM_ONLY }

    /** Chooses what the device does with a request. */
    @FunctionalInterface
    interface Script {
        Act on(int function, int address, int value);
    }

    final int[] registers = new int[100];
    final int[] coils = new int[100];
    final List<Integer> functions = new CopyOnWriteArrayList<>();
    /** The first address of each write, such as {@code 6@0}. */
    final List<String> writes = new CopyOnWriteArrayList<>();
    /** How long after the request {@link Act#LATE} does it. */
    static final int LATE_MILLIS = 700;
    volatile Script script = (f, a, v) -> Act.NORMAL;
    private final ServerSocket server;

    ScriptedDevice() throws IOException {
        server = new ServerSocket(0, 5, InetAddress.getLoopbackAddress());
        Thread.ofPlatform().daemon().start(() -> {
            while (!server.isClosed()) {
                try (Socket s = server.accept()) {
                    serve(s);
                } catch (IOException e) {
                    // the connection or the test ends
                }
            }
        });
    }

    String address() {
        return "127.0.0.1:" + server.getLocalPort();
    }

    private void serve(Socket s) throws IOException {
        DataInputStream in = new DataInputStream(s.getInputStream());
        while (true) {
            byte[] header = in.readNBytes(7);
            if (header.length < 7) {
                return;
            }
            byte[] pdu = in.readNBytes((header[4] & 0xFF) << 8 | (header[5] & 0xFF) - 1);
            int f = pdu[0];
            functions.add(f);
            if (f == 5 || f == 6 || f == 15 || f == 16 || f == 22 || f == 23) {
                writes.add(f + "@" + word(pdu, f == 23 ? 5 : 1));
            }
            Act act = script.on(f, pdu.length > 2 ? word(pdu, 1) : 0, pdu.length > 4 ? word(pdu, 3) : 0);
            if (act == Act.CLOSE) {
                return;
            }
            if (act == Act.DONE_AND_CLOSE) {
                answer(f, pdu);
                return;
            }
            if (act == Act.LATE) {
                Thread.ofPlatform().daemon().start(() -> {
                    try {
                        Thread.sleep(LATE_MILLIS);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                    answer(f, pdu);
                });
                continue;
            }
            byte[] answer = switch (act) {
                case REFUSE -> new byte[] {(byte) (f | 0x80), 1};
                case REFUSE_VALUE -> new byte[] {(byte) (f | 0x80), 3};
                case CONFIRM_ONLY -> java.util.Arrays.copyOf(pdu, 5);
                case SILENT -> null;
                default -> answer(f, pdu);
            };
            if (act == Act.WRONG_ECHO) {
                answer[4] ^= 1;
            }
            if (answer != null && act != Act.SILENT_BUT_DONE) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                out.write(header, 0, 4);
                out.write((answer.length + 1) >> 8);
                out.write(answer.length + 1);
                out.write(header[6]);
                out.write(answer);
                s.getOutputStream().write(out.toByteArray());
            }
        }
    }

    private static int word(byte[] b, int i) {
        return (b[i] & 0xFF) << 8 | b[i + 1] & 0xFF;
    }

    private byte[] answer(int f, byte[] pdu) {
        if (!List.of(1, 2, 3, 4, 5, 6, 15, 16, 22, 23).contains(f)) {
            return new byte[] {(byte) (f | 0x80), 1};
        }
        int address = word(pdu, 1);
        int value = word(pdu, 3);
        int count = f == 5 || f == 6 || f == 22 ? 1 : value;
        if (address + count > 100) {
            return new byte[] {(byte) (f | 0x80), 2};
        }
        switch (f) {
            case 1, 2 -> {
                byte[] out = new byte[2 + (count + 7) / 8];
                out[0] = (byte) f;
                out[1] = (byte) (out.length - 2);
                for (int i = 0; i < count; i++) {
                    out[2 + i / 8] |= (byte) (coils[address + i] << i % 8);
                }
                return out;
            }
            case 3, 4 -> {
                return registers(f, address, count);
            }
            case 5 -> coils[address] = value == 0 ? 0 : 1;
            case 6 -> registers[address] = value;
            case 15 -> {
                for (int i = 0; i < count; i++) {
                    coils[address + i] = pdu[6 + i / 8] >> i % 8 & 1;
                }
            }
            case 16 -> store(pdu, address, count, 6);
            case 22 -> {
                int or = word(pdu, 5);
                registers[address] = registers[address] & value | or & ~value & 0xFFFF;
                return pdu;
            }
            case 23 -> {
                store(pdu, word(pdu, 5), word(pdu, 7), 10);
                return registers(f, address, count);
            }
            default -> {
                return new byte[] {(byte) (f | 0x80), 1};
            }
        }
        return java.util.Arrays.copyOf(pdu, 5);
    }

    private void store(byte[] pdu, int address, int count, int from) {
        for (int i = 0; i < count; i++) {
            registers[address + i] = word(pdu, from + 2 * i);
        }
    }

    private byte[] registers(int f, int address, int count) {
        byte[] out = new byte[2 + 2 * count];
        out[0] = (byte) f;
        out[1] = (byte) (2 * count);
        for (int i = 0; i < count; i++) {
            out[2 + 2 * i] = (byte) (registers[address + i] >> 8);
            out[3 + 2 * i] = (byte) registers[address + i];
        }
        return out;
    }

    @Override
    public void close() throws IOException {
        server.close();
    }
}
