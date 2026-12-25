package com.monindo.protocol.modbus.cli.command;

import com.monindo.protocol.modbus.ModbusExceptionResponse;
import com.monindo.protocol.modbus.UnitId;
import com.monindo.protocol.modbus.cli.CliException;
import com.monindo.protocol.modbus.cli.Context;
import com.monindo.protocol.modbus.cli.ExitCode;
import com.monindo.protocol.modbus.cli.config.Pem;
import com.monindo.protocol.modbus.cli.config.Target;
import com.monindo.protocol.modbus.cli.output.OutputFormat;
import com.monindo.protocol.modbus.cli.output.Table;
import com.monindo.protocol.modbus.cli.output.Text;
import com.monindo.protocol.modbus.cli.tls.HandshakeFailure;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import picocli.CommandLine.Command;

/** {@code modbus doctor}: why a device does not answer. */
@Command(name = "doctor", description = "Check the settings, the TLS certificates, the connection and one read, and "
        + "say how to fix each failure.")
public final class DoctorCommand extends BaseCommand {

    private record Check(String name, String status, String detail, String fix) {
    }

    /** Makes the command. */
    public DoctorCommand(Context context) {
        super(context, "doctor");
    }

    @Override
    public Integer call() {
        OutputFormat format = format();
        List<Check> checks = new ArrayList<>();
        Target target = null;
        try {
            target = context.session().target();
            context.session().timeout();
            context.session().retries();
            checks.add(ok("settings", target.describe()));
        } catch (CliException e) {
            checks.add(fail("settings", e.getMessage(), "correct the option or the site profile"));
        }
        if (target instanceof Target.Tcp tcp && tcp.tls()) {
            certificates(checks);
        }
        if (target != null) {
            read(checks, target);
        }
        if (format == OutputFormat.TABLE) {
            Table t = new Table("CHECK", "STATUS", "DETAIL", "FIX");
            checks.forEach(c -> t.row(c.name(), c.status(), c.detail(), c.fix()));
            context.print(t.render());
        } else {
            Map<String, Object> doc = document();
            doc.put("checks", checks.stream().map(c -> {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("check", c.name());
                m.put("status", c.status());
                m.put("detail", c.detail());
                m.put("fix", c.fix());
                return m;
            }).toList());
            json(doc);
        }
        return checks.stream().anyMatch(c -> c.status().equals("fail")) ? ExitCode.PARTIAL.code()
                : ExitCode.SUCCESS.code();
    }

    private void certificates(List<Check> checks) {
        try {
            var files = context.session().tlsFiles();
            for (Certificate c : Pem.certificates(files.certificate())) {
                if (c instanceof X509Certificate x) {
                    var now = java.util.Date.from(context.host().clock().instant());
                    boolean valid = !now.before(x.getNotBefore()) && !now.after(x.getNotAfter());
                    checks.add(valid ? ok("certificate", "valid until " + x.getNotAfter().toInstant())
                            : fail("certificate", "not valid now: from " + x.getNotBefore().toInstant() + " to "
                                    + x.getNotAfter().toInstant(), "renew the certificate"));
                }
            }
            Pem.tls(files);
            checks.add(ok("tls files", "the key and the certificates load"));
        } catch (CliException e) {
            checks.add(fail("tls files", e.getMessage(), "check the paths and the PEM files"));
        }
    }

    private void read(List<Check> checks, Target target) {
        try {
            context.session().client();
            checks.add(ok("connection", "open"));
        } catch (RuntimeException e) {
            String fix = switch (target) {
                case Target.Serial s -> "check the port name, the permission to open it, and that no other program "
                        + "holds it";
                case Target.Tcp t -> "check the address, the port, the network route and the firewall; with TLS, "
                        + "check the certificates of both sides";
                case Target.Framed f -> "check the address and the port of the converter";
            };
            checks.add(fail("connection", Text.oneLine(e.getMessage()),
                    HandshakeFailure.of(e).map(HandshakeFailure::fix).orElse(fix)));
            return;
        }
        UnitId unit = context.session().unit(OptionalInt.empty());
        try {
            Reads.items(context.session().client(), unit, com.monindo.protocol.modbus.points.Table.HOLDING_REGISTER, 0, 1);
            checks.add(ok("read", "unit " + unit.value() + " answers"));
        } catch (ModbusExceptionResponse e) {
            checks.add(ok("read", "unit " + unit.value() + " answers with exception " + e.exceptionCode().value()));
        } catch (RuntimeException e) {
            checks.add(fail("read", Text.oneLine(e.getMessage()), target.serialFrames()
                    ? "check the unit id, the baud rate, the parity, the stop bits and the wiring; try "
                    + "'modbus scan units'"
                    : "check the unit id ('modbus scan units'), and whether the device limits its clients"));
        }
    }

    private static Check ok(String name, String detail) {
        return new Check(name, "ok", detail, "");
    }

    private static Check fail(String name, String detail, String fix) {
        return new Check(name, "fail", detail, fix);
    }
}
