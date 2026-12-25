---
name: modbus-troubleshoot
description: "Find why a Modbus device does not answer, answers with an exception, or gives a wrong value, with the modbus command. Use it for timeouts, exception codes, serial line problems, gateways, TLS failures and wrong numbers."
license: MIT-0
compatibility: "Needs the modbus command and a network or serial path to the Modbus devices."
metadata:
  modbus-cli-version: "@modbus-cli-version@"
---

# Troubleshoot Modbus

Use `--read-only` in every command of a diagnosis.

## Order of the checks

1. `modbus --read-only doctor` with the target of the failing device. It checks the settings, the TLS files, the
   connection and one read, and gives a fix for each failure.
2. No connection: check the address and the port, then the route and the firewall. Some devices accept only one or
   two clients at a time: another program can hold the connection.
3. Connection, but no answer: the unit id is often wrong. Behind a gateway, run `modbus scan units --units 1-20`.
4. Serial line: check the baud rate, the parity and the stop bits against the device. Then check the wiring (A and B
   can be swapped), the termination, and that only one master is on the line.
5. An exception code: see [references/exceptions.md](references/exceptions.md).
6. A wrong number: check the type, the word order, the scale and the address convention.
7. A value that does not stay after a write: another master or the program of the controller writes it again. Use
   `modbus watch` on the point. `modbus audit log` shows the changes that this computer sent.
8. Answers that are lost or slow from time to time: measure them with `ping` and `audit health`.

```
modbus --tcp 192.0.2.10 -u 1 --read-only ping --count 20
modbus --tcp 192.0.2.10 --read-only audit health --units 1-10 --count 50
```

9. A serial line device: its own counters tell if frames arrive damaged.

```
modbus --serial /dev/ttyUSB0 -u 1 --read-only diag echo
modbus --serial /dev/ttyUSB0 -u 1 --read-only diag counters
```

## Useful options

- `--verbose` shows each request on standard error.
- `--timeout 3s` for a slow device or gateway, `--retries 2` for reads on a line that loses answers.
- `--rtu-tcp HOST:PORT`, `--ascii-tcp` or `--rtu-udp` when a serial converter does not speak Modbus TCP.
- `--anomaly-reports` writes a JSON line for each protocol fault of a device. Show it to the human before anybody
  shares it: it holds bytes of their traffic.
