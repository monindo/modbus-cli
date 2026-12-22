package com.monindo.protocol.modbus.cli;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.DataInputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** A device that stays silent for a function that it does not have, as some serial devices do. */
class SilentDeviceTest {

    @TempDir
    Path dir;

    /** Answers function 17 only, when {@code serverId}; else nothing. */
    private static ServerSocket device(boolean serverId) throws IOException {
        ServerSocket server = new ServerSocket(0, 5, InetAddress.getLoopbackAddress());
        Thread.ofPlatform().daemon().start(() -> {
            try (Socket s = server.accept()) {
                DataInputStream in = new DataInputStream(s.getInputStream());
                while (true) {
                    byte[] header = in.readNBytes(7);
                    if (header.length < 7) {
                        return;
                    }
                    byte[] pdu = in.readNBytes((header[5] & 0xFF) - 1);
                    if (serverId && pdu[0] == 17) {
                        // transaction, protocol 0, length 5, unit; function 17, byte count 2, id, run indicator
                        s.getOutputStream().write(new byte[] {header[0], header[1], 0, 0, 0, 5, header[6],
                            17, 2, 1, -1});
                    }
                }
            } catch (IOException e) {
                // the test ends
            }
        });
        return server;
    }

    private CliRun identify(TestSite site, ServerSocket device) {
        return site.run("--tcp", "127.0.0.1:" + device.getLocalPort(), "--timeout", "200ms", "identify");
    }

    @Test
    void identifyTriesBothFunctions() throws IOException {
        try (TestSite site = TestSite.start(dir)) {
            try (ServerSocket device = device(true)) {
                CliRun run = identify(site, device);
                assertThat(run.code()).as(run.err()).isZero();
                assertThat(run.out()).contains("01ff");
                assertThat(run.err()).contains("function 43/14");
            }
            try (ServerSocket device = device(false)) {
                assertThat(identify(site, device).code()).isEqualTo(3);
            }
        }
    }
}
