# Simulator, gateway, page in a browser, TLS and MCP

The servers run until Ctrl+C or `--duration`. Run them in the background when you must do something else.

## Simulate a device

```
modbus sim --duration 1m
modbus --site plant sim --map --duration 1m
modbus sim --from before.json --duration 1m
modbus sim --file simulation.yaml --duration 1m
modbus --tcp 127.0.0.1:1502 --read-only read hr:0
```

`sim` gives a built-in boiler room, the point map of a site, the items of a snapshot or a simulation file. It listens
on 127.0.0.1:1502 and refuses writes without `--allow-write`. Use it to test a command before you use a device.

## Forward clients to a target

`gateway run` is a Modbus TCP server that sends each request to the same unit id of the target, such as a serial line.
It is a program for the human: give them the command, do not start it on your own.

```
modbus --serial /dev/ttyUSB0 --baud 19200 gateway run --listen 0.0.0.0:1502 --units 1-10 --allow-from 192.168.1.0/24
```

It refuses every write without `--allow-write ADDRESS` or `--allow-write-role ROLE`. With `--listen-tls FILE` it
serves Modbus/TCP Security.

## Page in a browser

`modbus ui` shows the target in a browser of this computer, with a confirmation before each write. Do not start it on
your own. The address that it prints holds the key of the session: it must not be shared.

## Modbus/TCP Security

```
modbus tls cert certs --server localhost --client operator=operator --client viewer
modbus --tls localhost:1802 --tls-files certs/viewer-tls.yaml --read-only doctor
```

`tls cert` makes test certificates. They are not for a plant: the key of the authority is not encrypted. Never show
the content of a key file.

## MCP

`modbus mcp` serves tools to an agent: `doctor`, `identify`, `ping`, `probe`, `scan_units`, `scan_addresses`, `survey`,
`read`, `dump`, `snapshot`, `watch`, `audit_health` and `audit_log`. The tool `write` exists only when the human
started `modbus mcp --allow-write`. It changes only the points of the `mcp.writable` list of the site profile, inside
their limits. With `--validate-each-write`, the human confirms each write. A refusal is final: do not try another way
to write, also not in a shell.

No tool runs `probe-write`. The tool `probe` changes no device, but it writes a report file with the address and the values
of the device: tell the human where it is.
