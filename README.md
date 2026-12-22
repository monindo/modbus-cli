# modbus-cli

`modbus` is a command-line tool for Modbus. It reads and writes the values of devices, finds what answers, follows
values, and simulates devices. It speaks Modbus TCP, Modbus/TCP Security, and RTU and ASCII on serial lines or
through converters. It is made for people and for AI agents.

```
modbus --tcp 192.0.2.10 -u 1 read hr:100 --type float32 --order cdab
```

## Features

- **Read** coils, discrete inputs and registers, as numbers or text, with types, word order and scale.
- **Point maps:** give names and units to addresses with a CSV file, and use the names in the commands.
- **Find:** check a connection, scan unit ids and readable addresses, read the identification of a device.
- **Change** values safely: a dry run, a confirmation, an audit trail, and a read-only lock.
- **Follow** values: one line for each change.
- **Keep and check:** snapshots, restore and undo, a survey of a site, a commissioning checkout with a report.
- **Simulate** devices: a built-in boiler room, your own file, or your point map.
- **Publish** the values of your scripts, files and HTTP addresses as a Modbus server
  ([how](docs/guides/publish-values-from-scripts.md)).
- **Automate:** JSON output with a schema, exit codes, agent skills and an MCP server.
- **Connect:** a gateway to serial lines, test certificates for Modbus/TCP Security, and a web explorer.

## Quick start

You need Java 21 or later. Build the self-contained jar (see [Build](#build)), then start the simulator in one
terminal:

```
alias modbus='java -jar /path/to/modbus-cli-VERSION-all.jar'
modbus sim
```

In a second terminal:

```
modbus --tcp 127.0.0.1:1502 -u 1 identify
modbus --tcp 127.0.0.1:1502 -u 1 read ir:0 --type int16 --scale 0.1
modbus --tcp 127.0.0.1:1502 -u 1 dump ir --count 3
modbus --tcp 127.0.0.1:1502 -u 1 watch ir:0 ir:1 --duration 10s
```

The simulator refuses writes. To try a write, start it with `modbus sim --allow-write 127.0.0.1`, then:

```
modbus --tcp 127.0.0.1:1502 -u 1 write hr:0 550 --dry-run
modbus --tcp 127.0.0.1:1502 -u 1 write hr:0 550
```

[Read your first value](docs/tutorials/read-your-first-value.md) does the same steps with explanations.

## Safety

A change moves real equipment. Before a change, `modbus` shows the items as they are and asks you to confirm.
`--dry-run` sends nothing. `--read-only` refuses every change. Each change goes into an audit trail. Modbus TCP has
no authentication: use Modbus/TCP Security, or a network that you trust. See [Safety](docs/concepts/safety.md).

To report a vulnerability, read [SECURITY.md](SECURITY.md).

## Documentation

See [docs/README.md](docs/README.md). `modbus describe` lists each command and option in JSON.

## Build

`modbus` uses the Monindo Modbus libraries. Build them first, in this order, then this repository:

```
(cd ../modbus-java-common && mvn -B install)
(cd ../modbus-java-client && mvn -B install)
(cd ../modbus-java-server && mvn -B install)
(cd ../modbus-java-serial && mvn -B install)
mvn -B package
```

The self-contained jar is `target/modbus-cli-VERSION-all.jar`.

## Licence

AGPL-3.0-only (see [LICENSE](LICENSE)). The agent skills are under MIT-0. See [NOTICE](NOTICE) for the third-party
code in the self-contained jar.

MODBUS is a registered trademark of Schneider Electric USA, Inc., used under licence by the Modbus Organization, Inc.
This project is not affiliated with or endorsed by them.
