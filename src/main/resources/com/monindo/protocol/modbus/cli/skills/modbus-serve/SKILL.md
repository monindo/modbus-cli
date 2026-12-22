---
name: modbus-serve
description: "Publish values from scripts, files, HTTP or standard input as a Modbus server with the modbus serve command, and run a program when a master writes. Use it when the human wants a PLC, SCADA or BMS to read their data over Modbus."
license: MIT-0
compatibility: "Needs the modbus command."
metadata:
  modbus-cli-version: "@modbus-cli-version@"
---

# Publish values over Modbus

`modbus serve CONFIG` is a Modbus server. Its values come from programs, files, HTTP addresses or standard input.
See [references/configuration.md](references/configuration.md).

## Steps

1. Ask which master reads the values, which addresses and types it expects, and if it must write.
2. Write the YAML file. Give `writable: true` only to points that the human wants to change.
3. Check it. This runs each source once and starts no server:

```bash
modbus serve serve.yaml --check
```

4. Start it on this computer and read the values:

```bash
modbus serve serve.yaml --duration 1m
modbus --tcp 127.0.0.1:1502 --read-only read hr:0
```

5. Ask the human before you open it to the network or allow writes. Both change who can reach their equipment.

An `on-write` program changes equipment. Show it to the human before you run the server with `--allow-write`.
