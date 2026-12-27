package com.monindo.protocol.modbus.cli.safety;

import com.monindo.protocol.modbus.cli.point.References;
import com.monindo.protocol.modbus.ModbusException;
import com.monindo.protocol.modbus.ModbusExceptionResponse;
import com.monindo.protocol.modbus.ModbusTimeoutException;
import com.monindo.protocol.modbus.cli.CliException;
import com.monindo.protocol.modbus.cli.Context;
import com.monindo.protocol.modbus.cli.ExitCode;
import com.monindo.protocol.modbus.cli.config.SiteProfile;
import com.monindo.protocol.modbus.cli.output.Text;
import com.monindo.protocol.modbus.points.Point;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * The safety rules of a command that changes a device, in this order: the read-only lock, the plan with the values
 * before, the gate of the agents (only for a host of an agent: {@link AgentGate}), the dry run, the confirmation, the
 * send, and one line in the audit trail for each request. Not thread-safe.
 */
public final class SafetyGate {

    /** How one request of a plan is sent. */
    @FunctionalInterface
    public interface Sender {
        /**
         * Sends one request.
         *
         * @param request the request
         * @throws ModbusException the failure of the request
         */
        void send(Change request);
    }

    /** What happened to a plan. */
    public enum Result {
        /** Each request was sent, and the device accepted it. */
        SENT,
        /** {@code --dry-run}: nothing was sent. */
        DRY_RUN
    }

    private final Context context;
    private final String command;

    /**
     * The gate of one command.
     *
     * @param context the run
     * @param command the command name, for the audit trail: {@code write}, {@code relinquish}
     */
    public SafetyGate(Context context, String command) {
        this.context = Objects.requireNonNull(context, "context");
        this.command = Objects.requireNonNull(command, "command");
    }

    /**
     * The first rule: the read-only lock; for a host of an agent, also the commands that an agent may run. Call it
     * before any request, also before the reads of the plan.
     *
     * @throws CliException with {@link ExitCode#REFUSED} when a rule refuses the change
     */
    public void checkAllowed() {
        Optional<String> lock = context.session().readOnlyReason();
        if (lock.isPresent()) {
            throw new CliException(ExitCode.REFUSED, "refused: read-only, because " + lock.get()
                    + ". Nothing was sent.");
        }
        // Checked before any request: an agent must not even read from a target that the command line names.
        if (context.host().agent().isPresent() && (!context.options().targetKeys().isEmpty()
                || context.options().unit() != null)) {
            throw new CliException(ExitCode.REFUSED, "refused: an agent writes only to the target and the units of the "
                    + "site profile. Nothing was sent.");
        }
        if (context.host().agent().isPresent() && !AgentGate.COMMANDS.contains(command)) {
            throw new CliException(ExitCode.REFUSED, "refused: an agent cannot run '" + command + "'. Nothing was "
                    + "sent.");
        }
    }

    /**
     * The gate of the agents, for a host of an agent: each request must be in the {@code mcp.writable} list of the
     * site profile, read again for each command, so that an edit of the profile applies to the next call.
     */
    private void checkAgent(List<Change> plan) {
        if (context.host().agent().isEmpty()) {
            return;
        }
        Optional<SiteProfile> profile = context.session().profile();
        if (profile.isEmpty()) {
            throw new CliException(ExitCode.REFUSED, "refused: an agent writes only with a site profile that lists "
                    + "what it may write (mcp.writable). Nothing was sent.");
        }
        AgentGate agents = new AgentGate(profile.get());
        for (Change c : plan) {
            Optional<Point> point = profile.get().points().stream()
                    .filter(p -> c.point().map(p.name()::equals).orElse(false)).findFirst();
            int unit = point.map(p -> context.session().unit(References.unit(p)).value()).orElse(c.unit());
            Optional<String> no = unit == 0 && context.session().target().serialFrames()
                    ? Optional.of("an agent cannot broadcast") : agents.refusal(c, unit);
            if (no.isPresent()) {
                throw new CliException(ExitCode.REFUSED, "refused: the site profile '" + profile.get().name()
                        + "' does not let an agent " + c.summary() + ": " + no.get() + ". Nothing was sent.");
            }
        }
    }

    /**
     * Applies the dry run, the confirmation, the send and the audit trail to a plan.
     *
     * @param plan the requests, in the order to send them
     * @param sender how to send one request
     * @return {@link Result#DRY_RUN} with {@code --dry-run}, else {@link Result#SENT}
     * @throws CliException with {@link ExitCode#REFUSED} when the change is not confirmed, with {@link ExitCode#INTERNAL}
     *         when the audit trail cannot be written
     * @throws ModbusException the failure of a request; the requests after it are not sent
     */
    public Result apply(List<Change> plan, Sender sender) {
        if (confirmPlan(plan) == Result.DRY_RUN) {
            return Result.DRY_RUN;
        }
        for (Change c : plan) {
            send(c, plan, sender);
        }
        return Result.SENT;
    }

    /**
     * Applies the rules before the first request of a plan: the locks, the dry run, the confirmation, and opens the
     * audit trail. For a command that sends its requests one by one with {@link #send}, such as a checkout.
     *
     * @param plan the requests that the command can send, in order; the confirmation shows them
     * @return {@link Result#DRY_RUN} with {@code --dry-run}: send nothing; else {@link Result#SENT}: send them
     * @throws CliException with {@link ExitCode#REFUSED} when the change is not confirmed, with {@link ExitCode#INTERNAL}
     *         when the audit trail cannot be opened
     */
    public Result confirmPlan(List<Change> plan) {
        checkAllowed();
        checkAgent(plan);
        if (context.options().dryRun()) {
            return Result.DRY_RUN;
        }
        confirm(plan);
        context.session().audit().open();
        return Result.SENT;
    }

    /**
     * Sends one request of a confirmed plan, and writes its audit line.
     *
     * @param request the request
     * @param plan the plan that {@link #confirmPlan} confirmed, for the message when the audit trail fails
     * @param sender how to send it
     * @throws CliException with {@link ExitCode#INTERNAL} when the audit trail cannot be written
     * @throws ModbusException the failure of the request; its audit line is written
     */
    public void send(Change request, List<Change> plan, Sender sender) {
        AuditTrail audit = context.session().audit();
        try {
            sender.send(request);
        } catch (ModbusException e) {
            record(audit, request, failure(e), plan, true);
            throw e;
        }
        record(audit, request, "ok", plan, false);
    }

    private void confirm(List<Change> plan) {
        boolean agent = context.host().requester().isPresent();
        if (context.options().yes() && !agent) {
            return;
        }
        String question = (plan.size() == 1 ? describe(plan.get(0))
                : plan.size() + " changes, the first: " + describe(plan.get(0))) + ". Send?";
        Optional<Boolean> answer = context.host().confirmer().ask(List.copyOf(plan), question);
        if (answer.isEmpty() && agent) {
            throw new CliException(ExitCode.REFUSED, "refused: nobody confirmed the change. Nothing was sent.");
        }
        if (answer.isEmpty()) {
            throw new CliException(ExitCode.REFUSED, "refused: no terminal can confirm the change. Give --yes to "
                    + "confirm it, or --dry-run to see it. Nothing was sent.");
        }
        if (!answer.get()) {
            throw new CliException(ExitCode.REFUSED, "not confirmed. Nothing was sent.");
        }
    }

    /** One line that says what a request does, for the confirmation and the notes. */
    public String describe(Change c) {
        String broadcast = c.unit() == 0 && context.session().target().serialFrames()
                ? " (BROADCAST: every device on the line)" : "";
        return Text.oneLine(c.summary() + " on unit " + c.unit() + broadcast + " at "
                + context.session().target().describe()
                + (c.before().isEmpty() ? "" : ", items before: " + c.before()));
    }

    private void record(AuditTrail audit, Change r, String result, List<Change> plan, boolean failed) {
        Map<String, Object> line = new LinkedHashMap<>();
        line.put("via", context.host().requester().orElse("cli"));
        line.put("command", command);
        line.put("site", context.session().profile().map(p -> (Object) p.name()).orElse(null));
        line.put("target", context.session().target().describe());
        line.put("unit", r.unit());
        line.put("service", r.service());
        line.put("point", r.point().orElse(null));
        line.put("table", r.table().map(t -> (Object) t.label()).orElse(null));
        line.put("address", r.address().isPresent() ? r.address().getAsInt() : null);
        line.put("before", r.before().isEmpty() ? null : r.before());
        line.put("sent", r.after().isEmpty() ? null : r.after());
        line.put("request", r.fields());
        line.put("result", result);
        try {
            audit.record(line);
        } catch (IOException e) {
            int index = plan.indexOf(r);
            List<String> sent = new ArrayList<>();
            for (Change done : plan.subList(0, failed ? index : index + 1)) {
                sent.add(describe(done));
            }
            throw new CliException(ExitCode.INTERNAL, "the audit trail " + audit.file() + " cannot be written: "
                    + Text.oneLine(e.getMessage()) + ". Sent before the stop: "
                    + (sent.isEmpty() ? "nothing" : String.join("; ", sent)) + ".");
        }
    }

    /** The {@code result} field of a request that failed: the exception code, or {@code timeout}. */
    static String failure(ModbusException e) {
        if (e instanceof ModbusTimeoutException) {
            return "timeout";
        }
        if (e instanceof ModbusExceptionResponse response) {
            return "exception:" + response.exceptionCode().value();
        }
        return e.getClass().getSimpleName().replace("Modbus", "").replace("Exception", "").toLowerCase(Locale.ROOT);
    }
}
