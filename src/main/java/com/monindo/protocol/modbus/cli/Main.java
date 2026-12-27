package com.monindo.protocol.modbus.cli;

import com.monindo.protocol.modbus.cli.command.CompleteCommand;
import com.monindo.protocol.modbus.cli.command.CompletionCommand;
import com.monindo.protocol.modbus.cli.command.DescribeCommand;
import com.monindo.protocol.modbus.cli.command.DoctorCommand;
import com.monindo.protocol.modbus.cli.command.DumpCommand;
import com.monindo.protocol.modbus.cli.command.GatewayCommand;
import com.monindo.protocol.modbus.cli.command.TlsCommand;
import com.monindo.protocol.modbus.cli.command.UiCommand;
import com.monindo.protocol.modbus.cli.command.IdentifyCommand;
import com.monindo.protocol.modbus.cli.command.MapCommand;
import com.monindo.protocol.modbus.cli.command.MaskWriteCommand;
import com.monindo.protocol.modbus.cli.command.PingCommand;
import com.monindo.protocol.modbus.cli.command.ReadCommand;
import com.monindo.protocol.modbus.cli.command.ScanCommand;
import com.monindo.protocol.modbus.cli.command.ServeCommand;
import com.monindo.protocol.modbus.cli.command.McpCommand;
import com.monindo.protocol.modbus.cli.command.CheckoutCommand;
import com.monindo.protocol.modbus.cli.command.SurveyCommand;
import com.monindo.protocol.modbus.cli.command.RawCommand;
import com.monindo.protocol.modbus.cli.command.ProbeCommand;
import com.monindo.protocol.modbus.cli.command.ProbeWriteCommand;
import com.monindo.protocol.modbus.cli.command.FileCommand;
import com.monindo.protocol.modbus.cli.command.FifoCommand;
import com.monindo.protocol.modbus.cli.command.DiagCommand;
import com.monindo.protocol.modbus.cli.command.UndoCommand;
import com.monindo.protocol.modbus.cli.command.SnapshotCommand;
import com.monindo.protocol.modbus.cli.command.RestoreCommand;
import com.monindo.protocol.modbus.cli.command.DiffCommand;
import com.monindo.protocol.modbus.cli.command.AuditCommand;
import com.monindo.protocol.modbus.cli.command.SimCommand;
import com.monindo.protocol.modbus.cli.command.SiteCommand;
import com.monindo.protocol.modbus.cli.command.SkillsCommand;
import com.monindo.protocol.modbus.cli.command.VersionCommand;
import com.monindo.protocol.modbus.cli.command.WatchCommand;
import com.monindo.protocol.modbus.cli.command.WriteCommand;
import java.io.OutputStreamWriter;
import java.io.PrintStream;
import java.io.PrintWriter;
import java.io.Writer;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import picocli.CommandLine;

/** The entry point of {@code modbus}. */
public final class Main {

    // Held here: java.util.logging keeps a logger only while something refers to it.
    private static final Logger LIBRARY = Logger.getLogger("com.monindo.protocol.modbus");
    private static final Logger ANOMALY = Logger.getLogger("com.monindo.protocol.modbus.anomaly");

    private Main() {
    }

    /**
     * Runs one command and exits with its exit code. This is the only call of {@code System.exit} in the CLI: the exit
     * code is the result of a command line.
     *
     * @param args the arguments of the command line
     */
    public static void main(String[] args) {
        PrintWriter out = writer(System.out);
        PrintWriter err = writer(System.err);
        logging(err);
        int code = run(args, out, err, System.console() != null);
        out.flush();
        err.flush();
        System.exit(code);
    }

    /**
     * Runs one command.
     *
     * @param args the arguments of the command line
     * @param out where the data goes
     * @param err where the diagnostics go
     * @param terminal whether a person reads the output: the default output format follows it
     * @return the exit code, one of {@link ExitCode}
     */
    public static int run(String[] args, PrintWriter out, PrintWriter err, boolean terminal) {
        return run(args, out, err, terminal, Host.system());
    }

    /**
     * Runs one command on a host.
     *
     * @param args the arguments of the command line
     * @param out where the data goes
     * @param err where the diagnostics go
     * @param terminal whether a person reads the output
     * @param host the computer: environment, terminal, serial ports, clock
     * @return the exit code, one of {@link ExitCode}
     */
    public static int run(String[] args, PrintWriter out, PrintWriter err, boolean terminal, Host host) {
        RootCommand root = new RootCommand();
        try (Context context = new Context(out, err, terminal, root, host)) {
            return commandLine(context, root).execute(args);
        }
    }

    /**
     * Looks at a run without a command: the profile, the target and the locks that the options give.
     *
     * @param <T> what the caller wants to know
     * @param options the global options
     * @param host the computer
     * @param look reads the context; it connects to nothing
     * @return what {@code look} gave
     */
    public static <T> T look(List<String> options, Host host, Function<Context, T> look) {
        RootCommand root = new RootCommand();
        PrintWriter none = new PrintWriter(Writer.nullWriter());
        try (Context context = new Context(none, none, false, root, host)) {
            List<String> line = new ArrayList<>(options);
            line.add("version");
            commandLine(context, root).parseArgs(line.toArray(String[]::new));
            return look.apply(context);
        }
    }

    /** The command tree of a context, with its output streams and failure handlers. */
    static CommandLine commandLine(Context context, RootCommand root) {
        CommandLine cl = new CommandLine(root);
        cl.addSubcommand(new DoctorCommand(context));
        cl.addSubcommand(new CommandLine(new ScanCommand(context))
                .addSubcommand(new ScanCommand.Units(context))
                .addSubcommand(new ScanCommand.Addresses(context)));
        cl.addSubcommand(new IdentifyCommand(context));
        cl.addSubcommand(new PingCommand(context));
        cl.addSubcommand(new ReadCommand(context));
        cl.addSubcommand(new DumpCommand(context));
        cl.addSubcommand(new WriteCommand(context));
        cl.addSubcommand(new MaskWriteCommand(context));
        cl.addSubcommand(new WatchCommand(context));
        cl.addSubcommand(new CommandLine(new MapCommand(context))
                .addSubcommand(new MapCommand.Check(context))
                .addSubcommand(new MapCommand.Diff(context))
                .addSubcommand(new MapCommand.Import(context))
                .addSubcommand(new MapCommand.Export(context)));
        cl.addSubcommand(new SimCommand(context));
        cl.addSubcommand(new ServeCommand(context));
        cl.addSubcommand(new CommandLine(new GatewayCommand(context))
                .addSubcommand(new GatewayCommand.Run(context)));
        cl.addSubcommand(new CommandLine(new TlsCommand(context))
                .addSubcommand(new TlsCommand.Cert(context)));
        cl.addSubcommand(new SnapshotCommand(context));
        cl.addSubcommand(new DiffCommand(context));
        cl.addSubcommand(new RestoreCommand(context));
        cl.addSubcommand(new UndoCommand(context));
        cl.addSubcommand(new SurveyCommand(context));
        cl.addSubcommand(new ProbeCommand(context));
        cl.addSubcommand(new ProbeWriteCommand(context));
        cl.addSubcommand(new CheckoutCommand(context));
        cl.addSubcommand(new McpCommand(context));
        cl.addSubcommand(new UiCommand(context));
        cl.addSubcommand(new CommandLine(new DiagCommand(context))
                .addSubcommand(new DiagCommand.Echo(context))
                .addSubcommand(new DiagCommand.Counters(context))
                .addSubcommand(new DiagCommand.Status(context))
                .addSubcommand(new DiagCommand.Control(context)));
        cl.addSubcommand(new CommandLine(new FileCommand(context))
                .addSubcommand(new FileCommand.Get(context))
                .addSubcommand(new FileCommand.Put(context)));
        cl.addSubcommand(new FifoCommand(context));
        cl.addSubcommand(new RawCommand(context));
        cl.addSubcommand(new CommandLine(new AuditCommand(context))
                .addSubcommand(new AuditCommand.Log(context))
                .addSubcommand(new AuditCommand.Health(context)));
        cl.addSubcommand(new CommandLine(new SiteCommand(context))
                .addSubcommand(new SiteCommand.Add(context))
                .addSubcommand(new SiteCommand.Change(context))
                .addSubcommand(new SiteCommand.ListSites(context))
                .addSubcommand(new SiteCommand.Show(context))
                .addSubcommand(new SiteCommand.Use(context))
                .addSubcommand(new SiteCommand.Remove(context)));
        cl.addSubcommand(new CommandLine(new SkillsCommand(context))
                .addSubcommand(new SkillsCommand.ListSkills(context))
                .addSubcommand(new SkillsCommand.Show(context))
                .addSubcommand(new SkillsCommand.Install(context))
                .addSubcommand(new SkillsCommand.Update(context))
                .addSubcommand(new SkillsCommand.Remove(context)));
        cl.addSubcommand(new CompletionCommand(context));
        cl.addSubcommand(new CompleteCommand(context));
        cl.addSubcommand(new DescribeCommand(context));
        cl.addSubcommand(new VersionCommand(context));
        // An argument never names a file of arguments. Set after the subcommands, for all of them.
        cl.setExpandAtFiles(false);
        cl.setOut(context.outWriter());
        cl.setErr(context.errWriter());
        cl.setParameterExceptionHandler(Failures::usage);
        cl.setExecutionExceptionHandler(Failures::execution);
        return cl;
    }

    /**
     * The CLI reports the events of the libraries itself, so their log is off. The anomaly reports stay: each is one
     * line on standard error, without the header of the default log format.
     */
    private static void logging(PrintWriter err) {
        LIBRARY.setLevel(Level.OFF);
        ANOMALY.setLevel(Level.INFO);
        ANOMALY.setUseParentHandlers(false);
        ANOMALY.addHandler(new Handler() {
            @Override
            public void publish(LogRecord record) {
                err.println(record.getMessage());
            }

            @Override
            public void flush() {
                err.flush();
            }

            @Override
            public void close() {
                err.flush();
            }
        });
    }

    private static PrintWriter writer(PrintStream stream) {
        return new PrintWriter(new OutputStreamWriter(stream, stream.charset()), true);
    }
}
