package com.monindo.protocol.modbus.cli.command;

import com.monindo.protocol.modbus.ModbusException;
import com.monindo.protocol.modbus.cli.CliException;
import com.monindo.protocol.modbus.cli.Context;
import com.monindo.protocol.modbus.cli.ExitCode;
import com.monindo.protocol.modbus.cli.config.SecureFiles;
import com.monindo.protocol.modbus.cli.output.Html;
import com.monindo.protocol.modbus.cli.output.Markup;
import com.monindo.protocol.modbus.cli.output.OutputFormat;
import com.monindo.protocol.modbus.cli.output.Table;
import com.monindo.protocol.modbus.cli.output.Text;
import com.monindo.protocol.modbus.cli.safety.Change;
import com.monindo.protocol.modbus.cli.safety.SafetyGate;
import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;

/** {@code checkout}: command the points of a plan, check what follows, and write the values before back. */
@Command(name = "checkout", description = "Run a checkout plan: command points, check the expected values, then "
        + "write the values before back, also after a failure or Ctrl+C.")
public final class CheckoutCommand extends BaseCommand {

    @Parameters(paramLabel = "PLAN", description = "The checkout plan in YAML.")
    private String file;

    @Option(names = "--report", paramLabel = "FILE", description = "Write an HTML report to this file.")
    private String report;

    @Option(names = "--junit", paramLabel = "FILE", description = "Write a JUnit XML report to this file.")
    private String junit;

    public CheckoutCommand(Context context) {
        super(context, "checkout");
    }

    /** The end of one step. */
    private record Outcome(String name, String status, String expected, String actual) {
    }

    @Override
    public Integer call() {
        OutputFormat format = format();
        SafetyGate gate = new SafetyGate(context, "checkout");
        gate.checkAllowed();
        CheckoutPlan plan = CheckoutPlan.load(context, file);
        plan.site().ifPresent(s -> {
            if (!context.session().profile().map(p -> p.name().equals(s)).orElse(false)) {
                throw new CliException(ExitCode.REFUSED, "refused: the plan is for the site '" + Text.escape(s)
                        + "'. Nothing was sent.");
            }
        });
        // Every command and its value before, so that the whole plan is confirmed once and can be undone.
        List<Change> commands = new ArrayList<>();
        Map<CheckoutPlan.Step, Change> byStep = new LinkedHashMap<>();
        for (CheckoutPlan.Step s : plan.steps()) {
            if (s.command().isPresent()) {
                var point = s.command().get();
                List<String> values = List.of(s.value().orElseThrow());
                Change c = Writes.plan(context, point, Writes.encode(point, values), values);
                if (c.before().isEmpty()) {
                    throw new CliException(ExitCode.REFUSED, "refused: the value before of " + Text.escape(s.name())
                            + " cannot be read, so it cannot be written back. Nothing was sent.");
                }
                commands.add(c);
                byStep.put(s, c);
            }
        }
        Writes.checkFunctions(context, commands, false);
        if (!commands.isEmpty() && gate.confirmPlan(commands) == SafetyGate.Result.DRY_RUN) {
            Changes.report(this, gate, SafetyGate.Result.DRY_RUN, commands);
            return ExitCode.SUCCESS.code();
        }
        Loops loop = new Loops(context);
        CountDownLatch restored = new CountDownLatch(1);
        // On Ctrl+C: end the waits, then hold the client open until the values before are written back.
        Runnable remove = context.session().beforeStop(() -> {
            try {
                if (!restored.await(30, TimeUnit.SECONDS)) {
                    context.diagnostic("warning: stopped before every value was written back: see 'audit log'");
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        List<Outcome> outcomes = new ArrayList<>();
        List<String> notRestored = new ArrayList<>();
        List<Map<String, Object>> items = new ArrayList<>();
        List<Change> sent = new ArrayList<>();
        try {
            boolean stopped = false;
            for (CheckoutPlan.Step s : plan.steps()) {
                if (stopped || context.session().stopped()) {
                    end(outcomes, new Outcome(s.name(), "not-run", s.expect().describe(), ""));
                    continue;
                }
                Change c = byStep.get(s);
                if (c != null) {
                    // Listed before it is sent: after a timeout the device may have the value.
                    sent.add(c);
                    try {
                        gate.send(c, commands, x -> Writes.send(context, x, false));
                    } catch (com.monindo.protocol.modbus.ModbusExceptionResponse e) {
                        sent.remove(sent.size() - 1);
                        end(outcomes, new Outcome(s.name(), "fail", s.expect().describe(), e.getMessage()));
                        continue;
                    } catch (ModbusException e) {
                        end(outcomes, new Outcome(s.name(), "error", s.expect().describe(), e.getMessage()));
                        stopped = true;
                        continue;
                    }
                }
                Outcome o = observe(s, loop);
                stopped = o == null;
                end(outcomes, o != null ? o : new Outcome(s.name(), "not-run", s.expect().describe(), ""));
            }
        } finally {
            try {
                restore(gate, sent, notRestored, items);
            } finally {
                restored.countDown();
                remove.run();
            }
        }
        long passed = outcomes.stream().filter(o -> o.status().equals("pass")).count();
        String summary = passed + " of " + outcomes.size() + " points passed; " + (sent.size() - notRestored.size())
                + " of " + sent.size() + " values written back";
        write(report, html(summary, outcomes, notRestored));
        write(junit, junit(outcomes, notRestored));
        if (format == OutputFormat.JSON) {
            Map<String, Object> doc = document();
            doc.put("passed", passed);
            doc.put("points", outcomes.stream().map(CheckoutCommand::row).toList());
            doc.put("notRestored", notRestored);
            doc.put("notRestoredItems", items);
            json(doc);
        } else {
            Table t = new Table("POINT", "STATUS", "EXPECTED", "ACTUAL");
            outcomes.forEach(o -> t.row(o.name(), o.status(), o.expected(), o.actual()));
            context.print(t.render());
            context.println(summary);
        }
        return passed == outcomes.size() && notRestored.isEmpty() ? ExitCode.SUCCESS.code() : ExitCode.PARTIAL.code();
    }

    private void end(List<Outcome> outcomes, Outcome o) {
        outcomes.add(o);
        context.progress("step", row(o));
    }

    private static Map<String, Object> row(Outcome o) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("name", o.name());
        m.put("status", o.status());
        m.put("expected", o.expected());
        m.put("actual", o.actual());
        return m;
    }

    /** Reads until the expectation is met or the settle time ends; {@code null} when the run stops. */
    private Outcome observe(CheckoutPlan.Step s, Loops loop) {
        long end = System.nanoTime() + s.settle().toNanos();
        while (true) {
            Reads.Value v = Reads.read(context, List.of(s.observed()), 0).get(0);
            String actual = v.failure().map(e -> e.getMessage()).orElseGet(() -> Rows.text(v.value()));
            if (v.failure().isEmpty() && s.expect().met(v.value())) {
                return new Outcome(s.name(), "pass", s.expect().describe(), actual);
            }
            long left = end - System.nanoTime();
            if (left <= 0) {
                return new Outcome(s.name(), v.failure().isPresent() ? "error" : "fail", s.expect().describe(),
                        actual);
            }
            if (!loop.pause(Duration.ofNanos(Math.min(left, 1_000_000_000L)))) {
                return null;
            }
        }
    }

    private void restore(SafetyGate gate, List<Change> sent, List<String> notRestored,
            List<Map<String, Object>> items) {
        List<Change> back = new ArrayList<>(sent.stream().map(c -> new Change(c.unit(), c.service(), c.point(),
                c.table(), c.address(), c.after(), c.before(), Optional.empty(), Map.of(),
                "write back " + c.before() + " to " + c.table().orElseThrow().label() + ":"
                        + c.address().orElseThrow())).toList());
        Collections.reverse(back);
        for (Change c : back) {
            try {
                gate.send(c, back, x -> Writes.send(context, x, false));
            } catch (ModbusException | CliException e) {
                notRestored.add(c.summary() + " on unit " + c.unit() + ": " + Text.oneLine(e.getMessage()));
                items.add(Changes.notRestored(c, e.getMessage()));
                context.diagnostic("error: not done: " + notRestored.get(notRestored.size() - 1));
            }
        }
    }

    private void write(String target, String content) {
        if (target == null) {
            return;
        }
        try {
            SecureFiles.write(context.host().directory().resolve(target), content);
        } catch (IOException e) {
            throw new CliException(ExitCode.INTERNAL, Text.escape(target) + ": cannot be written: "
                    + SecureFiles.reason(e));
        }
    }

    private String html(String summary, List<Outcome> outcomes, List<String> notRestored) {
        Html html = new Html("Modbus checkout")
                .paragraph(context.host().clock().instant() + " at " + context.session().target().describe() + ". "
                        + summary + ".")
                .table(List.of("Point", "Status", "Expected", "Actual"), outcomes.stream()
                        .map(o -> List.of(o.name(), o.status(), o.expected(), o.actual())).toList());
        if (!notRestored.isEmpty()) {
            html.heading("Not written back").table(List.of("Change"), notRestored.stream().map(List::of).toList());
        }
        return html.render();
    }

    private static String junit(List<Outcome> outcomes, List<String> notRestored) {
        long failed = outcomes.stream().filter(o -> o.status().equals("fail")).count();
        long errors = outcomes.stream().filter(o -> o.status().equals("error")).count()
                + (notRestored.isEmpty() ? 0 : 1);
        long skipped = outcomes.stream().filter(o -> o.status().equals("not-run")).count();
        Markup m = new Markup().open("testsuite", "name", "modbus checkout",
                "tests", Integer.toString(outcomes.size() + 1), "failures", Long.toString(failed),
                "errors", Long.toString(errors), "skipped", Long.toString(skipped));
        for (Outcome o : outcomes) {
            m.open("testcase", "name", o.name());
            String message = "expected " + o.expected() + ", got " + o.actual();
            switch (o.status()) {
                case "fail" -> m.open("failure", "message", message).close();
                case "error" -> m.open("error", "message", message).close();
                case "not-run" -> m.open("skipped").close();
                default -> {
                    // passed
                }
            }
            m.close();
        }
        m.open("testcase", "name", "values written back");
        if (!notRestored.isEmpty()) {
            m.open("error", "message", String.join("; ", notRestored)).close();
        }
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" + m.close().close().render();
    }
}
