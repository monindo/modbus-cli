package com.monindo.protocol.modbus.cli;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

/** Opens a local file in the default browser of the person. The program and its arguments are fixed, with no shell. */
final class Browser {

    private Browser() {
    }

    /** The command of an operating system, before the path of the file. */
    static List<String> command(String os) {
        String name = os.toLowerCase(Locale.ROOT);
        if (name.startsWith("mac")) {
            return List.of("/usr/bin/open");
        }
        return name.startsWith("windows") ? List.of("rundll32", "url.dll,FileProtocolHandler") : List.of("xdg-open");
    }

    /**
     * Opens a file.
     *
     * @param file the file; its path holds no secret, because other users can list the arguments of a process
     * @return whether the program started
     */
    static boolean open(Path file) {
        List<String> line = new java.util.ArrayList<>(command(System.getProperty("os.name", "")));
        line.add(file.toString());
        try {
            new ProcessBuilder(line).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .start().getOutputStream().close();
            return true;
        } catch (IOException e) {
            return false;
        }
    }
}
