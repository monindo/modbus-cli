package com.monindo.protocol.modbus.cli.command;

import com.monindo.protocol.modbus.cli.CommandRunner;
import com.monindo.protocol.modbus.cli.Context;
import com.monindo.protocol.modbus.cli.Host;
import com.monindo.protocol.modbus.cli.Main;
import com.monindo.protocol.modbus.cli.safety.Confirmer;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;

/**
 * Runs command lines in this process, with the options of the command that serves them.
 *
 * @param fixed           the options that every line gets
 * @param readOnlyChanges whether a change is refused too
 * @param host            the host of a line, with the one that confirms its changes
 */
record InProcess(List<String> fixed, boolean readOnlyChanges, Function<Confirmer, Host> host)
        implements CommandRunner {

    InProcess(Context context, boolean readOnlyChanges, Function<Confirmer, Host> host) {
        this(fixed(context), readOnlyChanges, host);
    }

    @Override
    public Outcome run(List<String> line) {
        return command(true, line, host.apply(question -> Optional.empty()));
    }

    @Override
    public Outcome change(List<String> line, Confirmer confirmer) {
        return command(readOnlyChanges, line, host.apply(confirmer));
    }

    /** The options of this run that each command of a tool keeps. */
    private static List<String> fixed(Context context) {
        List<String> fixed = new ArrayList<>(List.of("--output=json"));
        var options = context.options();
        options.targetKeys().forEach((k, v) -> fixed.add("--" + k + "=" + v));
        add(fixed, "--site", options.site());
        add(fixed, "--tls-files", options.tlsFiles());
        add(fixed, "--timeout", options.timeout());
        add(fixed, "--retries", options.retries());
        add(fixed, "--register-writes", options.registerWrites());
        add(fixed, "--unit", options.unit());
        return fixed;
    }

    /** Runs one command of a tool: the options of the server, then the line of the call. */
    private Outcome command(boolean readOnly, List<String> line, Host host) {
        List<String> args = new ArrayList<>(fixed);
        if (readOnly) {
            args.add("--read-only");
        }
        // An argument of the call wins over the option of the server.
        int end = line.indexOf("--");
        List<String> options = end < 0 ? line : line.subList(0, end);
        if (options.stream().anyMatch(a -> a.startsWith("--unit="))) {
            args.removeIf(a -> a.startsWith("--unit="));
        }
        if (options.stream().anyMatch(a -> a.startsWith("--output="))) {
            args.remove("--output=json");
        }
        args.addAll(line);
        StringWriter out = new StringWriter();
        StringWriter err = new StringWriter();
        int code = Main.run(args.toArray(String[]::new), new PrintWriter(out, true), new PrintWriter(err, true),
                false, host);
        return new Outcome(code, out.toString(), err.toString());
    }

    private static void add(List<String> args, String option, Object value) {
        if (value != null) {
            args.add(option + "=" + value);
        }
    }
}
