# MCP server

`modbus mcp` speaks the Model Context Protocol on standard input and output, versions 2026-07-28 and 2025-11-25.
The target options of the command (`--site`, `--tcp`, `--serial`, ...) apply to each tool. `--unit` is the default
unit.

| Tool | Command |
|---|---|
| `doctor`, `identify`, `ping`, `probe` | the same command |
| `scan_units`, `scan_addresses`, `survey` | `scan`, `survey` |
| `read`, `dump`, `snapshot` | `read`, `dump`, `snapshot` |
| `watch` | `watch`, 1 to 60 seconds |
| `audit_health`, `audit_log` | `audit health`, `audit log` |

These tools change no device. `probe` writes its report to a file in the directory where the server runs. The report holds
the address, the point names and the values of the device. No tool takes a target or a file name. The server answers one message at a time. A
result over 256 KiB is refused.

## The write tool

| Tool | Command | Arguments |
|---|---|---|
| `write` | `write` | `point`: a name of the point map; `values`: texts |

It is served with `--allow-write` only. Then the site profile gives the target and the units: `--tcp`, `--serial`,
`--unit` and the like are refused, as are `--yes` and `--dry-run`. A write must be in `mcp.writable`, inside its `min`
and `max`. An agent cannot send a broadcast.

With `--validate-each-write`, the person confirms each write with MCP elicitation: a form with one field, `confirm`.
The server waits for the answer. The write is not sent when the answer is not `accept` with `confirm` true, or when the
value before changed.
