# Command reference

This page lists every command of `modbus`, its options and its output formats, and the exit codes.
`modbus describe` gives the same content in JSON, for programs and agents.
`modbus describe --output md` writes this page.

## `modbus`

Read and write Modbus devices, be a device, simulate a site, and work with AI agents.

```text
modbus [--help] [--version] [GLOBAL OPTIONS] COMMAND
```

| Option | Value | Description |
|---|---|---|
| `-o`, `--output` | `FORMAT`: `table`, `json`, `jsonl`, `csv`, `md` | Output format: table, json, jsonl, csv or md, as the command allows. Default: table on a terminal when the command has a table, else json. Global: it applies to every command. |
| `--site` | `NAME` | The site profile to use. Default: the MODBUS_SITE environment variable, else the site of 'modbus site use'. Global: it applies to every command. |
| `--tcp` | `HOST[:PORT]` | A Modbus TCP server. The default port is 502. No encryption and no authentication. Global: it applies to every command. |
| `--tls` | `HOST[:PORT]` | A Modbus/TCP Security server. The default port is 802. Needs --tls-files or a site profile with a tls section. Global: it applies to every command. |
| `--tls-files` | `FILE` | A YAML file with the keys certificate, key, ca and verify-hostname (PEM files). Global: it applies to every command. |
| `--serial` | `PORT` | A serial port of this computer, such as /dev/ttyUSB0 or COM3. Global: it applies to every command. |
| `--rtu-tcp` | `HOST:PORT` | RTU frames over TCP, to a serial converter. Global: it applies to every command. |
| `--ascii-tcp` | `HOST:PORT` | ASCII frames over TCP, to a serial converter. Global: it applies to every command. |
| `--rtu-udp` | `HOST:PORT` | RTU frames over UDP, to a serial converter. Global: it applies to every command. |
| `--mode` | `MODE` | With --serial: rtu or ascii. Default: rtu. Global: it applies to every command. |
| `--baud` | `RATE` | With --serial: the speed. Default: 19200. Global: it applies to every command. |
| `--parity` | `PARITY` | With --serial: even, odd or none. Default: even. Global: it applies to every command. |
| `--data-bits` | `N` | With --serial: the data bits. Default: 8 for rtu, 7 for ascii. Global: it applies to every command. |
| `--stop-bits` | `N` | With --serial: the stop bits. Default: 1, or 2 without parity. Global: it applies to every command. |
| `--half-duplex` | `MODE` | With --serial: how an RS-485 adapter switches: automatic, driver or rts. Default: automatic. Global: it applies to every command. |
| `-u`, `--unit` | `ID` | The unit id (slave address), 0 to 255. 0 on a serial line is a broadcast. Default: the unit of the point or of the site profile, else 255 over TCP and 1 on a serial line. Global: it applies to every command. |
| `--timeout` | `DURATION` | The time to wait for an answer, 100ms to 60s. Default: 1s. Global: it applies to every command. |
| `--retries` | `N` | The retries of a read, 0 to 5. Default: 0. A write is sent once. Global: it applies to every command. |
| `--register-writes` | `FUNCTIONS` | The functions that the device has to write holding registers: both, single (06 only) or multiple (16 only). Default: the site profile, else both: 06 for one register, 16 for more. Global: it applies to every command. |
| `--yes` |  | Confirm the change without a question. Needed to change a device when no terminal can ask. Global: it applies to every command. |
| `--dry-run` |  | Show the requests that would change a device and the values before; send no change. Global: it applies to every command. |
| `--read-only` |  | Refuse every change, with exit code 5. Also MODBUS_READ_ONLY=1, or read-only: true in the site profile. Global: it applies to every command. |
| `--anomaly-reports` |  | Write a report of each protocol anomaly of a device on standard error, as one JSON line. Global: it applies to every command. |
| `--verbose` |  | Write each request and its time on standard error. Global: it applies to every command. |
| `--quiet` |  | Write the data only: no notes and no warnings on standard error. Errors stay. Global: it applies to every command. |
| `-h`, `--help` |  | Show this help message and exit. |
| `-V`, `--version` |  | Print version information and exit. |

## `modbus audit`

Show the trail of the changes, or check the health of units.

```text
modbus audit [--help] COMMAND
```

| Option | Value | Description |
|---|---|---|
| `-h`, `--help` |  | Show the help of this command. |

## `modbus audit health`

Read one register of each unit several times and report lost answers and answer times.

```text
modbus audit health [--help] [--units=LIST] [--count=N] [GLOBAL OPTIONS]
```

Output formats: `table`, `json`. JSON schema: `modbus-cli/audit-health/1`.

| Option | Value | Description |
|---|---|---|
| `-h`, `--help` |  | Show the help of this command. |
| `--units` | `LIST` | The unit ids. Default: the units of the point map, else --unit. |
| `--count` | `N` | The reads of each unit, 1 to 1000. Default: 10. Default: `10`. |

## `modbus audit log`

Show the changes that this computer sent.

```text
modbus audit log [--help] [--session=ID] [--last=N] [GLOBAL OPTIONS]
```

Output formats: `table`, `json`. JSON schema: `modbus-cli/audit-log/1`.

| Option | Value | Description |
|---|---|---|
| `-h`, `--help` |  | Show the help of this command. |
| `--session` | `ID` | The changes of one session. |
| `--last` | `N` | The newest N lines. Default: 50. Default: `50`. |

## `modbus checkout`

Run a checkout plan: command points, check the expected values, then write the values before back, also after a failure or Ctrl+C.

```text
modbus checkout [--help] [--report=FILE] [--junit=FILE] [GLOBAL OPTIONS] PLAN
```

Output formats: `table`, `json`. JSON schema: `modbus-cli/checkout/1`.

| Parameter | Description |
|---|---|
| `PLAN` | The checkout plan in YAML. |

| Option | Value | Description |
|---|---|---|
| `-h`, `--help` |  | Show the help of this command. |
| `--report` | `FILE` | Write an HTML report to this file. |
| `--junit` | `FILE` | Write a JUnit XML report to this file. |

## `modbus completion`

Print the completion script of a shell: bash, zsh, fish or powershell. The script completes the commands, the options, the site names, and the devices and objects in the cache of the site; it never reads the network. Load it in bash with: source <(modbus completion bash).

```text
modbus completion [--help] [GLOBAL OPTIONS] SHELL
```

Output formats: `table`.

| Parameter | Description |
|---|---|
| `SHELL` | The shell: bash, zsh, fish or powershell. |

| Option | Value | Description |
|---|---|---|
| `-h`, `--help` |  | Show the help of this command. |

## `modbus describe`

Describe every command, its options and outputs, the exit codes, the limits and the short names: in JSON for programs and agents, or as the Markdown reference pages.

```text
modbus describe [--help] [--page=PAGE] [GLOBAL OPTIONS]
```

Output formats: `json`, `md`. JSON schema: `modbus-cli/describe/1`.

| Option | Value | Description |
|---|---|---|
| `-h`, `--help` |  | Show the help of this command. |
| `--page` | `PAGE` | With --output md: the page to write: commands (the command reference) or limits. Default: commands. Default: `commands`. |

## `modbus diag`

Diagnostic functions of serial line devices. Many TCP devices do not have them.

```text
modbus diag [--help] COMMAND
```

| Option | Value | Description |
|---|---|---|
| `-h`, `--help` |  | Show the help of this command. |

## `modbus diag control`

Change the state of a device (function 8): restart its communication, make it listen only, or clear its counters. It goes through the safety checks of a write.

```text
modbus diag control [--help] --action=ACTION [GLOBAL OPTIONS]
```

Output formats: `table`, `json`. JSON schema: `modbus-cli/diag-control/1`.

| Option | Value | Description |
|---|---|---|
| `-h`, `--help` |  | Show the help of this command. |
| `--action` | `ACTION` | restart, listen-only, clear-counters or clear-overrun. |

## `modbus diag counters`

Read the diagnostic register and the counters of the line (function 8).

```text
modbus diag counters [--help] [GLOBAL OPTIONS]
```

Output formats: `table`, `json`. JSON schema: `modbus-cli/diag-counters/1`.

| Option | Value | Description |
|---|---|---|
| `-h`, `--help` |  | Show the help of this command. |

## `modbus diag echo`

Send data and check that the device gives it back (function 8, sub-function 0).

```text
modbus diag echo [--help] [GLOBAL OPTIONS]
```

Output formats: `table`, `json`. JSON schema: `modbus-cli/diag-echo/1`.

| Option | Value | Description |
|---|---|---|
| `-h`, `--help` |  | Show the help of this command. |

## `modbus diag status`

Read the exception status, the communication event counter and log (functions 7, 11, 12).

```text
modbus diag status [--help] [GLOBAL OPTIONS]
```

Output formats: `table`, `json`. JSON schema: `modbus-cli/diag-status/1`.

| Option | Value | Description |
|---|---|---|
| `-h`, `--help` |  | Show the help of this command. |

## `modbus diff`

List the items that differ between two snapshots, or between a snapshot and the device now (--live).

```text
modbus diff [--help] [--live] [GLOBAL OPTIONS] SNAPSHOT [SNAPSHOT]
```

Output formats: `table`, `json`. JSON schema: `modbus-cli/diff/1`.

| Parameter | Description |
|---|---|
| `SNAPSHOT` | The first snapshot. |
| `SNAPSHOT` (optional) | The second snapshot. |

| Option | Value | Description |
|---|---|---|
| `-h`, `--help` |  | Show the help of this command. |
| `--live` |  | Compare with the items of the device now. |

## `modbus doctor`

Check the settings, the TLS certificates, the connection and one read, and say how to fix each failure.

```text
modbus doctor [--help] [GLOBAL OPTIONS]
```

Output formats: `table`, `json`. JSON schema: `modbus-cli/doctor/1`.

| Option | Value | Description |
|---|---|---|
| `-h`, `--help` |  | Show the help of this command. |

## `modbus dump`

Read a range of one table and show the raw items. A block that the device refuses is reported, and the others are read.

```text
modbus dump [--help] [--from=ADDRESS] [--count=N] [--interpret] [GLOBAL OPTIONS] TABLE
```

Output formats: `table`, `json`, `csv`. JSON schema: `modbus-cli/dump/2`.

| Parameter | Description |
|---|---|
| `TABLE` | coil, di, ir or hr. |

| Option | Value | Description |
|---|---|---|
| `-h`, `--help` |  | Show the help of this command. |
| `--from` | `ADDRESS` | The first address, zero-based. Default: 0. Default: `0`. |
| `--count` | `N` | The number of items, 1 to 65536. Default: 10. Default: `10`. |
| `--interpret` |  | Also show the registers as integers, floating point numbers and text, in each word order, to find the right type. For hr and ir, at most 1000 registers. |

## `modbus fifo`

Read the FIFO queue at a holding register address (function 24).

```text
modbus fifo [--help] [GLOBAL OPTIONS] ADDRESS
```

Output formats: `table`, `json`. JSON schema: `modbus-cli/fifo/1`.

| Parameter | Description |
|---|---|
| `ADDRESS` | The address of the queue, 0 to 65535. |

| Option | Value | Description |
|---|---|---|
| `-h`, `--help` |  | Show the help of this command. |

## `modbus file`

Read and write file records (functions 20 and 21).

```text
modbus file [--help] COMMAND
```

| Option | Value | Description |
|---|---|---|
| `-h`, `--help` |  | Show the help of this command. |

## `modbus file get`

Read registers of a file.

```text
modbus file get [--help] [GLOBAL OPTIONS] FILE RECORD LENGTH
```

Output formats: `table`, `json`. JSON schema: `modbus-cli/file-get/1`.

| Parameter | Description |
|---|---|
| `FILE` | The file number, 1 to 65535. |
| `RECORD` | The first record, 0 to 9999. |
| `LENGTH` | The number of registers, at most 124. |

| Option | Value | Description |
|---|---|---|
| `-h`, `--help` |  | Show the help of this command. |

## `modbus file put`

Write registers of a file. It goes through the safety checks of a write.

```text
modbus file put [--help] [GLOBAL OPTIONS] FILE RECORD VALUE...
```

Output formats: `table`, `json`. JSON schema: `modbus-cli/file-put/1`.

| Parameter | Description |
|---|---|
| `FILE` | The file number, 1 to 65535. |
| `RECORD` | The first record, 0 to 9999. |
| `VALUE` | The registers, 0 to 65535. |

| Option | Value | Description |
|---|---|---|
| `-h`, `--help` |  | Show the help of this command. |

## `modbus gateway`

Forward Modbus TCP clients to a target, such as a serial line.

```text
modbus gateway [--help] [COMMAND]
```

Output formats: `table`, `json`. JSON schema: `modbus-cli/gateway/1`.

| Option | Value | Description |
|---|---|---|
| `-h`, `--help` |  | Show the help of this command. |

## `modbus gateway run`

Listen on TCP and forward each request to the same unit id of the target (--serial, --tcp, --rtu-tcp, ...). Without --allow-write every write is refused. Diagnostics, event and maker functions are not forwarded. Runs until Ctrl+C.

```text
modbus gateway run [--help] --units=LIST [--listen-tls=FILE] [--listen=HOST[:PORT]] [--allow-from=ADDRESS] [--allow-write=ADDRESS] [--allow-write-role=ROLE] [--duration=DURATION] [GLOBAL OPTIONS]
```

Output formats: `table`, `json`. JSON schema: `modbus-cli/gateway-run/1`.

| Option | Value | Description |
|---|---|---|
| `-h`, `--help` |  | Show the help of this command. |
| `--units` | `LIST` | The unit ids to forward, such as 1-10,20. Unit 0 is not forwarded. |
| `--listen-tls` | `FILE` | Serve Modbus/TCP Security, with the certificate, key and authorities of this YAML file. --tls-files stays for the target. |
| `--listen` | `HOST[:PORT]` | The TCP address to listen on. Default: 127.0.0.1:1502. With --tls-files the server speaks Modbus/TCP Security. With the global option --serial the server is on the serial line instead. |
| `--allow-from` | `ADDRESS` | A client address or subnet that may connect. Needed when the server listens on the network. |
| `--allow-write` | `ADDRESS` | A client address or subnet that may write the writable points; 'line' for the master of a serial line. Without it every write is refused. |
| `--allow-write-role` | `ROLE` | A role of a client certificate that may write the writable points. Needs --tls-files. |
| `--duration` | `DURATION` | Stop after this time. |

## `modbus identify`

Ask a device who it is: the identification objects (function 43/14) and the server ID (function 17, on a serial line). Many devices have neither.

```text
modbus identify [--help] [GLOBAL OPTIONS]
```

Output formats: `table`, `json`. JSON schema: `modbus-cli/identify/1`.

| Option | Value | Description |
|---|---|---|
| `-h`, `--help` |  | Show the help of this command. |

## `modbus map`

Check, compare, import and export point maps in CSV.

```text
modbus map [--help] COMMAND
```

| Option | Value | Description |
|---|---|---|
| `-h`, `--help` |  | Show the help of this command. |

## `modbus map check`

Read a point map and list each problem with its line, and the points that share items.

```text
modbus map check [--help] [GLOBAL OPTIONS] FILE
```

Output formats: `table`, `json`. JSON schema: `modbus-cli/map-check/2`.

| Parameter | Description |
|---|---|
| `FILE` | The CSV file. |

| Option | Value | Description |
|---|---|---|
| `-h`, `--help` |  | Show the help of this command. |

## `modbus map diff`

Compare two point maps: points added, removed or changed.

```text
modbus map diff [--help] [GLOBAL OPTIONS] OLD NEW
```

Output formats: `table`, `json`. JSON schema: `modbus-cli/map-diff/1`.

| Parameter | Description |
|---|---|
| `OLD` |  |
| `NEW` |  |

| Option | Value | Description |
|---|---|---|
| `-h`, `--help` |  | Show the help of this command. |

## `modbus map export`

Write the point map of the site profile as CSV.

```text
modbus map export [--help] [--file=FILE] [GLOBAL OPTIONS]
```

Output formats: `csv`. JSON schema: `modbus-cli/map-export/1`.

| Option | Value | Description |
|---|---|---|
| `-h`, `--help` |  | Show the help of this command. |
| `--file` | `FILE` | Write a new file in place of standard output. |

## `modbus map import`

Check a point map and add it to a site profile. It replaces the map that an earlier import gave.

```text
modbus map import [--help] [GLOBAL OPTIONS] FILE
```

Output formats: `table`, `json`. JSON schema: `modbus-cli/map-import/1`.

| Parameter | Description |
|---|---|
| `FILE` | The CSV file. |

| Option | Value | Description |
|---|---|---|
| `-h`, `--help` |  | Show the help of this command. |

## `modbus mask-write`

Change bits of one holding register (function 22): new = (old AND and-mask) OR (or-mask AND NOT and-mask). Or give --set and --clear.

```text
modbus mask-write [--help] [--and=MASK] [--or=MASK] [--set=BIT] [--clear=BIT] [GLOBAL OPTIONS] POINT
```

Output formats: `table`, `json`. JSON schema: `modbus-cli/mask-write/1`.

| Parameter | Description |
|---|---|
| `POINT` | A holding register: a name, or hr:N. |

| Option | Value | Description |
|---|---|---|
| `-h`, `--help` |  | Show the help of this command. |
| `--and` | `MASK` | The bits to keep, such as 0xFF00. |
| `--or` | `MASK` | The bits to set where the AND mask is 0. |
| `--set` | `BIT` | Bits to set, 0 to 15. |
| `--clear` | `BIT` | Bits to clear, 0 to 15. |

## `modbus mcp`

Serve tools to an AI agent over the Model Context Protocol, on standard input and output. The tools only read, unless --allow-write is given. The target and the site are the options of this command.

```text
modbus mcp [--help] [--allow-write] [--validate-each-write] [GLOBAL OPTIONS]
```

Output formats: `table`.

| Option | Value | Description |
|---|---|---|
| `-h`, `--help` |  | Show the help of this command. |
| `--allow-write` |  | Also serve the tool write. It changes only the points, within the limits, of the mcp.writable list of the site profile. Needs a site profile that is not read-only, with the target in it. |
| `--validate-each-write` |  | With --allow-write: the person confirms each write in the application of the agent before it is sent. A client that cannot ask cannot write. |

## `modbus ping`

Time a read of holding register 0. An exception response is also an answer: the device is there.

```text
modbus ping [--help] [--count=N] [GLOBAL OPTIONS]
```

Output formats: `table`, `json`. JSON schema: `modbus-cli/ping/1`.

| Option | Value | Description |
|---|---|---|
| `-h`, `--help` |  | Show the help of this command. |
| `--count` | `N` | The number of requests, 1 to 1000. Default: 4. Default: `4`. |

## `modbus probe`

Check how the command works with one unit, on a test bench, and write a report to a file: each read function, the points of the map, the diagnostic functions and the identification. It changes no value and no configuration. The report holds the address, the names and the values of the device. The command sends it to nobody.

```text
modbus probe [--help] [--range=TABLE:FIRST-LAST] [--file-record=FILE:RECORD:LENGTH] [--fifo=ADDRESS] [--file=FILE] [GLOBAL OPTIONS]
```

Output formats: `table`, `json`. JSON schema: `modbus-probe/2`.

| Option | Value | Description |
|---|---|---|
| `-h`, `--help` |  | Show the help of this command. |
| `--range` | `TABLE:FIRST-LAST` | Also read these addresses, such as hr:0-99. Can be repeated. Some devices clear a counter when it is read. |
| `--file-record` | `FILE:RECORD:LENGTH` | Check the read of a file record (function 20) there, such as 4:0:2. |
| `--fifo` | `ADDRESS` | Check the read of a queue (function 24) at this address. |
| `--file` | `FILE` | The report file. Default: probe-<date>-<id>.json in the working directory. |

## `modbus probe-write`

Check the write functions of one unit, on a test bench only, and write a report to a file. THE VALUES CHANGE: the command writes another value to each target, several times, then puts back the value from before, also after a failure and on Ctrl+C. Without --point and --range, it lists the points of the map that can be written, and sends nothing. The report holds the address, the names and the values of the device. The command sends it to nobody.

```text
modbus probe-write [--help] [--point=NAME] [--range=TABLE:FIRST-LAST] [--file=FILE] [GLOBAL OPTIONS]
```

Output formats: `table`, `json`. JSON schema: `modbus-probe-write/1`.

| Option | Value | Description |
|---|---|---|
| `-h`, `--help` |  | Show the help of this command. |
| `--point` | `NAME` | Change this point of the map: a coil or a holding register. Can be repeated. |
| `--range` | `TABLE:FIRST-LAST` | Change these coils or holding registers, such as hr:10-11. Each register is changed as a value of its own: name a value of several registers with --point. Can be repeated. |
| `--file` | `FILE` | The report file. Default: probe-write-<date>-<id>.json in the working directory. |

## `modbus raw`

Send a request with a user-defined function code (65 to 72, 100 to 110). It goes through the safety checks of a write.

```text
modbus raw [--help] [GLOBAL OPTIONS] FUNCTION [HEX]
```

Output formats: `table`, `json`. JSON schema: `modbus-cli/raw/1`.

| Parameter | Description |
|---|---|
| `FUNCTION` | The function code. |
| `HEX` (optional) | The data after the function code, in hexadecimal. |

| Option | Value | Description |
|---|---|---|
| `-h`, `--help` |  | Show the help of this command. |

## `modbus read`

Read points: names of the point map, or addresses such as hr:100 or 40101. Without a point, read every point of the map.

```text
modbus read [--help] [--type=TYPE] [--order=ORDER] [--scale=FACTOR] [--offset=NUMBER] [--length=N] [--count=N] [GLOBAL OPTIONS] [POINT...]
```

Output formats: `table`, `json`, `csv`. JSON schema: `modbus-cli/read/1`.

| Parameter | Description |
|---|---|
| `POINT` (optional) | A point name, or table:address. |

| Option | Value | Description |
|---|---|---|
| `-h`, `--help` |  | Show the help of this command. |
| `--type` | `TYPE` | For an address: bool, int16, uint16, int32, uint32, int64, uint64, float32, float64 or string. Default: bool for coils and discrete inputs, else uint16. |
| `--order` | `ORDER` | For an address: the word and byte order, abcd, cdab, badc or dcba. Default: abcd. |
| `--scale` | `FACTOR` | For an address: value = raw * scale + offset. |
| `--offset` | `NUMBER` | For an address: the offset of the value. |
| `--length` | `N` | For a string address: the number of registers. |
| `--count` | `N` | For an address: read this many consecutive values of the type. Default: 1. Default: `1`. |

## `modbus restore`

Write back the coils and holding registers of a snapshot that differ from the device. Inputs are not written.

```text
modbus restore [--help] [GLOBAL OPTIONS] SNAPSHOT
```

Output formats: `table`, `json`. JSON schema: `modbus-cli/restore/1`.

| Parameter | Description |
|---|---|
| `SNAPSHOT` | The snapshot file. |

| Option | Value | Description |
|---|---|---|
| `-h`, `--help` |  | Show the help of this command. |

## `modbus scan`

Find the units behind one target, or the addresses that a unit lets a client read. A scan only reads, one request at a time.

```text
modbus scan [--help] COMMAND
```

| Option | Value | Description |
|---|---|---|
| `-h`, `--help` |  | Show the help of this command. |

## `modbus scan addresses`

Find the addresses that one unit lets a client read, in one table or in all four.

```text
modbus scan addresses [--help] [--table=TABLE] [--from=ADDRESS] [--to=ADDRESS] [--pause=DURATION] [GLOBAL OPTIONS]
```

Output formats: `table`, `json`. JSON schema: `modbus-cli/scan-addresses/1`.

| Option | Value | Description |
|---|---|---|
| `-h`, `--help` |  | Show the help of this command. |
| `--table` | `TABLE` | coil, di, ir or hr. Default: all four. |
| `--from` | `ADDRESS` | The first address. Default: 0. Default: `0`. |
| `--to` | `ADDRESS` | The last address. Default: 999. Default: `999`. |
| `--pause` | `DURATION` | The time between two requests. Default: 20ms. Default: `20ms`. |

## `modbus scan units`

Read holding register 0 of each unit id of one target and list the units that answer.

```text
modbus scan units [--help] [--units=LIST] [--pause=DURATION] [GLOBAL OPTIONS]
```

Output formats: `table`, `json`. JSON schema: `modbus-cli/scan-units/1`.

| Option | Value | Description |
|---|---|---|
| `-h`, `--help` |  | Show the help of this command. |
| `--units` | `LIST` | The unit ids, such as 1-10,20. Default: 1-247. Default: `1-247`. |
| `--pause` | `DURATION` | The time between two requests. Default: 20ms. Default: `20ms`. |

## `modbus serve`

Publish values from programs, files, HTTP, standard input or generators as a Modbus server. It runs until --duration or Ctrl+C. Writes are refused without --allow-write.

```text
modbus serve [--help] [--listen=HOST[:PORT]] [--allow-from=ADDRESS] [--allow-write=ADDRESS] [--allow-write-role=ROLE] [--duration=DURATION] [--check] [--watch-config] [--metrics=HOST[:PORT]] [--metrics-allow-from=ADDRESS] [GLOBAL OPTIONS] CONFIG
```

Output formats: `table`, `json`. JSON schema: `modbus-cli/serve-check/1`.

| Parameter | Description |
|---|---|
| `CONFIG` | The configuration file in YAML. |

| Option | Value | Description |
|---|---|---|
| `-h`, `--help` |  | Show the help of this command. |
| `--listen` | `HOST[:PORT]` | The TCP address to listen on. Default: 127.0.0.1:1502. With --tls-files the server speaks Modbus/TCP Security. With the global option --serial the server is on the serial line instead. |
| `--allow-from` | `ADDRESS` | A client address or subnet that may connect. Needed when the server listens on the network. |
| `--allow-write` | `ADDRESS` | A client address or subnet that may write the writable points; 'line' for the master of a serial line. Without it every write is refused. |
| `--allow-write-role` | `ROLE` | A role of a client certificate that may write the writable points. Needs --tls-files. |
| `--duration` | `DURATION` | Stop after this time. |
| `--check` |  | Check the file and read each program, file and HTTP source once. No on-write program runs and no server starts. |
| `--watch-config` |  | Load the file again when it changes. SIGHUP does the same. |
| `--metrics` | `HOST[:PORT]` | Serve GET /metrics on this address, port 9464 by default. It has no authentication. |
| `--metrics-allow-from` | `ADDRESS` | A client address or subnet, such as 192.0.2.0/24, that may read the metrics; repeat it, at most 32 times. Needed when --metrics is not a loopback address. This computer may always read them. |

## `modbus sim`

Be one or more simulated devices: a built-in boiler room, a simulation file, or the point map of a site. It runs until --duration or Ctrl+C. Writes are refused without --allow-write.

```text
modbus sim [--help] [--listen=HOST[:PORT]] [--allow-from=ADDRESS] [--allow-write=ADDRESS] [--allow-write-role=ROLE] [--duration=DURATION] [--file=FILE] [--map] [--from=SNAPSHOT] [GLOBAL OPTIONS]
```

Output formats: `table`.

| Option | Value | Description |
|---|---|---|
| `-h`, `--help` |  | Show the help of this command. |
| `--listen` | `HOST[:PORT]` | The TCP address to listen on. Default: 127.0.0.1:1502. With --tls-files the server speaks Modbus/TCP Security. With the global option --serial the server is on the serial line instead. |
| `--allow-from` | `ADDRESS` | A client address or subnet that may connect. Needed when the server listens on the network. |
| `--allow-write` | `ADDRESS` | A client address or subnet that may write the writable points; 'line' for the master of a serial line. Without it every write is refused. |
| `--allow-write-role` | `ROLE` | A role of a client certificate that may write the writable points. Needs --tls-files. |
| `--duration` | `DURATION` | Stop after this time. |
| `--file` | `FILE` | A simulation file in YAML. |
| `--map` |  | Simulate the point map of the site profile. |
| `--from` | `SNAPSHOT` | Simulate the items of a snapshot. |

## `modbus site`

Manage the site profiles: the target, the safety settings and the point map of a site, in a YAML file of the configuration directory.

```text
modbus site [--help] [COMMAND]
```

| Option | Value | Description |
|---|---|---|
| `-h`, `--help` |  | Show the help of this command. |

## `modbus site add`

Write a site profile from the global options given with it: the target, --unit, --tls-files, --timeout, --retries, --register-writes and --read-only. The file has mode 0600. A read-only profile is never written over. Add points with 'modbus map import'.

```text
modbus site add [--help] [--force] [--description=TEXT] [GLOBAL OPTIONS] NAME
```

Output formats: `table`, `json`. JSON schema: `modbus-cli/site/1`.

| Parameter | Description |
|---|---|
| `NAME` | The name of the site: letters, digits, '.', '-' and '_', at most 64 characters. |

| Option | Value | Description |
|---|---|---|
| `-h`, `--help` |  | Show the help of this command. |
| `--force` |  | Write over the profile when it exists and is not read-only. |
| `--description` | `TEXT` | One line on the site, at most 200 characters. |

## `modbus site list`

List the site profiles, and the default site.

```text
modbus site list [--help] [GLOBAL OPTIONS]
```

Output formats: `table`, `json`. JSON schema: `modbus-cli/site-list/1`.

| Option | Value | Description |
|---|---|---|
| `-h`, `--help` |  | Show the help of this command. |

## `modbus site remove`

Delete a site profile. A read-only profile is not deleted: only an edit of its file removes the lock.

```text
modbus site remove [--help] [GLOBAL OPTIONS] NAME
```

Output formats: `table`, `json`. JSON schema: `modbus-cli/site/1`.

| Parameter | Description |
|---|---|
| `NAME` | The name of the site. |

| Option | Value | Description |
|---|---|---|
| `-h`, `--help` |  | Show the help of this command. |

## `modbus site set`

Change the settings of a site profile from the global options given with it: --unit, --timeout, --retries and --register-writes, or its description and the names of its units. The rest of the file stays, with its comments. A read-only profile is not changed.

```text
modbus site set [--help] [--description=TEXT] [--device=UNIT=NAME] [GLOBAL OPTIONS] NAME
```

Output formats: `table`, `json`. JSON schema: `modbus-cli/site/1`.

| Parameter | Description |
|---|---|
| `NAME` | The name of the site. |

| Option | Value | Description |
|---|---|---|
| `-h`, `--help` |  | Show the help of this command. |
| `--description` | `TEXT` | One line on the site, at most 200 characters. An empty text removes it. |
| `--device` | `UNIT=NAME` | The name of a unit behind the address of the site, such as 2=meter. An empty name removes it. Can be repeated. |

## `modbus site show`

Show the settings of a site profile: the default site when no name is given.

```text
modbus site show [--help] [GLOBAL OPTIONS] [NAME]
```

Output formats: `table`, `json`. JSON schema: `modbus-cli/site-show/1`.

| Parameter | Description |
|---|---|
| `NAME` (optional) | The name of the site. |

| Option | Value | Description |
|---|---|---|
| `-h`, `--help` |  | Show the help of this command. |

## `modbus site use`

Make a site the default: the commands use it when --site and MODBUS_SITE are not given. --none removes the default.

```text
modbus site use [--help] [--none] [GLOBAL OPTIONS] [NAME]
```

Output formats: `table`, `json`. JSON schema: `modbus-cli/site/1`.

| Parameter | Description |
|---|---|
| `NAME` (optional) | The name of the site. |

| Option | Value | Description |
|---|---|---|
| `-h`, `--help` |  | Show the help of this command. |
| `--none` |  | Use no site by default. |

## `modbus skills`

List, show, install, update and remove the agent skills of modbus: instructions that teach an AI agent to use this command safely.

```text
modbus skills [--help] [COMMAND]
```

Output formats: `table`.

| Option | Value | Description |
|---|---|---|
| `-h`, `--help` |  | Show the help of this command. |

## `modbus skills install`

Install skills in the skills directory of an agent. A file that you changed, or that modbus did not install, is kept unless --force is given. --dry-run shows the files and writes nothing.

```text
modbus skills install [--help] [--agent=AGENT] [--scope=SCOPE] [--dir=DIR] [--force] [GLOBAL OPTIONS] [SKILL...]
```

Output formats: `table`, `json`. JSON schema: `modbus-cli/skills/1`.

| Parameter | Description |
|---|---|
| `SKILL` (optional) | The skills to install. Default: all. |

| Option | Value | Description |
|---|---|---|
| `-h`, `--help` |  | Show the help of this command. |
| `--agent` | `AGENT` | The agent: claude (.claude/skills), generic (.agents/skills, read by several other agents) or auto (the agents found in the project or the home directory). Default: auto. |
| `--scope` | `SCOPE` | project (the Git repository of the working directory, else the working directory) or user (the home directory). Default: project. |
| `--dir` | `DIR` | A skills directory, used in place of --agent and --scope. |
| `--force` |  | Also replace or delete the files that you changed, and the files that modbus did not install. |

## `modbus skills list`

List the skills of this version of modbus, the agents and their skills directories, and the skills already installed in the project and the home directory.

```text
modbus skills list [--help] [GLOBAL OPTIONS]
```

Output formats: `table`, `json`. JSON schema: `modbus-cli/skills-list/1`.

| Option | Value | Description |
|---|---|---|
| `-h`, `--help` |  | Show the help of this command. |

## `modbus skills remove`

Remove the skills that modbus installed. A file that you changed is kept unless --force is given; other files are never touched. --dry-run shows the files and deletes nothing.

```text
modbus skills remove [--help] [--agent=AGENT] [--scope=SCOPE] [--dir=DIR] [--force] [GLOBAL OPTIONS] [SKILL...]
```

Output formats: `table`, `json`. JSON schema: `modbus-cli/skills/1`.

| Parameter | Description |
|---|---|
| `SKILL` (optional) | The skills to remove. Default: the skills installed. |

| Option | Value | Description |
|---|---|---|
| `-h`, `--help` |  | Show the help of this command. |
| `--agent` | `AGENT` | The agent: claude (.claude/skills), generic (.agents/skills, read by several other agents) or auto (the agents found in the project or the home directory). Default: auto. |
| `--scope` | `SCOPE` | project (the Git repository of the working directory, else the working directory) or user (the home directory). Default: project. |
| `--dir` | `DIR` | A skills directory, used in place of --agent and --scope. |
| `--force` |  | Also replace or delete the files that you changed, and the files that modbus did not install. |

## `modbus skills show`

Print a file of a skill: its SKILL.md, or another file of the skill.

```text
modbus skills show [--help] [GLOBAL OPTIONS] SKILL [FILE]
```

Output formats: `table`.

| Parameter | Description |
|---|---|
| `SKILL` | The skill, such as modbus-cli. |
| `FILE` (optional) | A file of the skill, such as references/objects.md. Default: SKILL.md. |

| Option | Value | Description |
|---|---|---|
| `-h`, `--help` |  | Show the help of this command. |

## `modbus skills update`

Update the skills that modbus installed to this version. A file that you changed is kept unless --force is given. --dry-run shows the files and writes nothing.

```text
modbus skills update [--help] [--agent=AGENT] [--scope=SCOPE] [--dir=DIR] [--force] [GLOBAL OPTIONS] [SKILL...]
```

Output formats: `table`, `json`. JSON schema: `modbus-cli/skills/1`.

| Parameter | Description |
|---|---|
| `SKILL` (optional) | The skills to update. Default: the skills installed. |

| Option | Value | Description |
|---|---|---|
| `-h`, `--help` |  | Show the help of this command. |
| `--agent` | `AGENT` | The agent: claude (.claude/skills), generic (.agents/skills, read by several other agents) or auto (the agents found in the project or the home directory). Default: auto. |
| `--scope` | `SCOPE` | project (the Git repository of the working directory, else the working directory) or user (the home directory). Default: project. |
| `--dir` | `DIR` | A skills directory, used in place of --agent and --scope. |
| `--force` |  | Also replace or delete the files that you changed, and the files that modbus did not install. |

## `modbus snapshot`

Read the points of the map, or ranges of addresses, into a snapshot for diff, restore and sim --from. It only reads.

```text
modbus snapshot [--help] [--range=TABLE:FIRST-LAST] [--file=FILE] [GLOBAL OPTIONS]
```

Output formats: `table`, `json`. JSON schema: `modbus-snapshot/1`.

| Option | Value | Description |
|---|---|---|
| `-h`, `--help` |  | Show the help of this command. |
| `--range` | `TABLE:FIRST-LAST` | Addresses to read, such as hr:0-99. Without it: the points of the map. |
| `--file`, `--to` | `FILE` | Write the snapshot to this file. --to is the earlier name. |

## `modbus survey`

Find the units behind one target, read their identification and, with --addresses, their readable addresses. It only reads.

```text
modbus survey [--help] [--units=LIST] [--addresses] [--to=ADDRESS] [--report=FILE] [GLOBAL OPTIONS]
```

Output formats: `table`, `json`. JSON schema: `modbus-cli/survey/1`.

| Option | Value | Description |
|---|---|---|
| `-h`, `--help` |  | Show the help of this command. |
| `--units` | `LIST` | The unit ids. Default: 1-247. Default: `1-247`. |
| `--addresses` |  | Also find the readable addresses of each unit, up to --to. |
| `--to` | `ADDRESS` | The last address of --addresses. Default: 999. Default: `999`. |
| `--report` | `FILE` | Also write an HTML report to this file. |

## `modbus tls`

Certificates for Modbus/TCP Security.

```text
modbus tls [--help] [COMMAND]
```

Output formats: `table`, `json`. JSON schema: `modbus-cli/tls/1`.

| Option | Value | Description |
|---|---|---|
| `-h`, `--help` |  | Show the help of this command. |

## `modbus tls cert`

Make test certificates in a directory: a certificate authority, a server certificate and client certificates with their Modbus role. Also a --tls-files file for each. The authority of the directory is used again. No file is replaced. For tests, not for a plant.

```text
modbus tls cert [--help] [--server=HOST] [--client=NAME[=ROLE]] [--days=<days>] [GLOBAL OPTIONS] DIRECTORY
```

Output formats: `table`, `json`. JSON schema: `modbus-cli/tls-cert/1`.

| Parameter | Description |
|---|---|
| `DIRECTORY` | Where the files go. |

| Option | Value | Description |
|---|---|---|
| `-h`, `--help` |  | Show the help of this command. |
| `--server` | `HOST` | A name or an IP address of the server; repeatable. Makes server.pem. |
| `--client` | `NAME[=ROLE]` | A client certificate NAME.pem, with its Modbus role; repeatable. |
| `--days` | `<days>` | Days that the certificates are valid, 1 to 3650 (365). Default: `365`. |

## `modbus ui`

Work with a device in a web browser on this computer: read, watch and write points, find units, check a device, compare, simulate and more. Each change asks for a confirmation in the page. Without a target or a default site, the page asks for the site or the device. Listens on a loopback address only. Runs until Ctrl+C, or until Quit in the page.

```text
modbus ui [--help] [--listen=ADDRESS:PORT] [--duration=DURATION] [--open] [--idle=DURATION] [--serve-config=FILE] [GLOBAL OPTIONS]
```

Output formats: `table`.

| Option | Value | Description |
|---|---|---|
| `-h`, `--help` |  | Show the help of this command. |
| `--listen` | `ADDRESS:PORT` | The loopback address and the TCP port of the page. Default: 127.0.0.1 and a free port. Other computers cannot connect. |
| `--duration` | `DURATION` | Stop after this time, 1s to 30d. |
| `--open` |  | Also open the page in the default browser of this computer. |
| `--idle` | `DURATION` | Stop by itself after this time without an open page, 10s to 30d. It never stops while a task runs. Default: no limit. |
| `--serve-config` | `FILE` | A configuration that the page may run with 'serve', which starts the programs that it names. Can be repeated, at most 16 times. The page can run no other. |

## `modbus undo`

Write back what a session changed: by default the last one. An item that changed since is left as it is.

```text
modbus undo [--help] [--session=ID] [GLOBAL OPTIONS]
```

Output formats: `table`, `json`. JSON schema: `modbus-cli/undo/1`.

| Option | Value | Description |
|---|---|---|
| `-h`, `--help` |  | Show the help of this command. |
| `--session` | `ID` | The session, as 'audit log' shows it. |

## `modbus version`

Show the version of the CLI, of the Modbus libraries that it was built with, and of the runtime.

```text
modbus version [--help] [GLOBAL OPTIONS]
```

Output formats: `table`, `json`. JSON schema: `modbus-cli/version/1`.

| Option | Value | Description |
|---|---|---|
| `-h`, `--help` |  | Show the help of this command. |

## `modbus watch`

Poll points and write one line for each change, until --duration, --count or Ctrl+C. Points that are close are read in one request.

```text
modbus watch [--help] [--type=TYPE] [--order=ORDER] [--scale=FACTOR] [--offset=NUMBER] [--length=N] [--count=N] [--poll=DURATION] [--duration=DURATION] [--changes=N] [GLOBAL OPTIONS] [POINT...]
```

Output formats: `table`, `jsonl`, `csv`. JSON schema: `modbus-cli/watch/1`.

| Parameter | Description |
|---|---|
| `POINT` (optional) | A point name, or table:address. |

| Option | Value | Description |
|---|---|---|
| `-h`, `--help` |  | Show the help of this command. |
| `--type` | `TYPE` | For an address: bool, int16, uint16, int32, uint32, int64, uint64, float32, float64 or string. Default: bool for coils and discrete inputs, else uint16. |
| `--order` | `ORDER` | For an address: the word and byte order, abcd, cdab, badc or dcba. Default: abcd. |
| `--scale` | `FACTOR` | For an address: value = raw * scale + offset. |
| `--offset` | `NUMBER` | For an address: the offset of the value. |
| `--length` | `N` | For a string address: the number of registers. |
| `--count` | `N` | For an address: read this many consecutive values of the type. Default: 1. Default: `1`. |
| `--poll` | `DURATION` | The time between two polls, 100ms to 1d. Default: 1s. Default: `1s`. |
| `--duration` | `DURATION` | Stop after this time. |
| `--changes` | `N` | Stop after this many lines, 1 to 1000000. |

## `modbus write`

Write a value to a point: a name of the point map, or an address such as hr:100. Several values fill consecutive items. The write is sent once.

```text
modbus write [--help] [--type=TYPE] [--order=ORDER] [--scale=FACTOR] [--offset=NUMBER] [--length=N] [--count=N] [--multiple] [GLOBAL OPTIONS] POINT VALUE...
```

Output formats: `table`, `json`. JSON schema: `modbus-cli/write/1`.

| Parameter | Description |
|---|---|
| `POINT` | A point name, or table:address. |
| `VALUE` | on or off for a coil; else a number or a text in the units of the point. Put -- before a negative number. |

| Option | Value | Description |
|---|---|---|
| `-h`, `--help` |  | Show the help of this command. |
| `--type` | `TYPE` | For an address: bool, int16, uint16, int32, uint32, int64, uint64, float32, float64 or string. Default: bool for coils and discrete inputs, else uint16. |
| `--order` | `ORDER` | For an address: the word and byte order, abcd, cdab, badc or dcba. Default: abcd. |
| `--scale` | `FACTOR` | For an address: value = raw * scale + offset. |
| `--offset` | `NUMBER` | For an address: the offset of the value. |
| `--length` | `N` | For a string address: the number of registers. |
| `--count` | `N` | For an address: read this many consecutive values of the type. Default: 1. Default: `1`. |
| `--multiple` |  | Use function 15 or 16 also for one item. |

## Exit codes

| Code | Name | Meaning |
|---|---|---|
| 0 | `success` | success |
| 1 | `internal` | internal error |
| 2 | `usage` | usage error: unknown option, bad value, options that do not go together |
| 3 | `no-answer` | no answer: no connection, timeout |
| 4 | `device-error` | the device answered with an exception response, or with a frame that is not valid |
| 5 | `refused` | refused by a safety rule: read-only, not confirmed, not allowed by the profile |
| 6 | `partial` | partial result: some points failed, the others are in the output |
| 130 | `interrupted` | stopped by SIGINT (Ctrl+C) |
| 143 | `terminated` | stopped by SIGTERM |
