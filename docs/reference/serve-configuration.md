# Configuration of serve

`modbus serve CONFIG` reads one YAML file. An unknown key is an error.

## File

| Key | Meaning | Default |
|---|---|---|
| `unit` | unit id of the points of `points` | `--unit`, else 1 |
| `points` | points of that unit | |
| `identification` | `vendor`, `product`, `revision` for function 43/14 | none |
| `units` | more units: a list of `{unit, identification, points}` | |
| `concurrency` | programs and requests that run at the same time, 1 to 64 | 4 |

## Point

| Key | Meaning |
|---|---|
| `name`, `address`, `type`, `length`, `order`, `scale`, `offset`, `measure` | as in a [point map](../how-to/make-a-point-map.md) |
| `unit` | unit id of this point |
| one source | `value`, `exec`, `file`, `http`, `stdin`, `wave`, `count` or `toggle` |
| `writable` | `true` lets an allowed master write a coil or a holding register |
| `min`, `max` | limits of a value, after scale and offset |
| `on-failure` | `exception` (default): a read gives exception 04. `keep`: a read gives the last value |
| `status` | address of a coil or discrete input that is 1 while the source has failed |
| `on-write` | `{command, env, timeout}`; the program that a write runs. Timeout 2s, at most 30s |

A point needs a source or `writable: true`. Two points cannot share an address. An address without a point gives
exception 02.

## Sources

| Source | Keys |
|---|---|
| `value` | the value itself |
| `exec` | `command`, `env`, `every` (10s), `timeout` (5s), `pointer` |
| `file` | `path`, `every` (10s), `pointer` |
| `http` | `url` (http or https), `every` (10s), `timeout` (10s), `pointer` |
| `stdin` | `true`, or `{stale-after: DURATION}` |
| `wave` | `min`, `max`, `period` |
| `count` | `step`, `every` |
| `toggle` | a duration, for a coil or discrete input |

- A value is the first line of the output. With `pointer`, the output is JSON and `pointer` selects the value
  (RFC 6901, for example `/sensors/0/temperature`).
- Relative paths start at the directory of the file.
- A source fails when: the program ends with a code other than 0, the time runs out, the HTTP status is not 2xx, the
  output is larger than 64 KiB, or the value does not fit the point. HTTP redirects are not followed.
- Before the first value of `exec`, `file`, `http` or `stdin`, a read gives exception 04.

## Standard input

One JSON object on each line:

```json
{"point": "flow-temperature", "value": 41.5}
{"point": "flow-temperature", "error": "sensor broken"}
{"unit": 2, "point": "flow-temperature", "value": 40}
```

## Programs

`command` is a list: the program and its arguments. There is no shell. The environment holds `PATH`, `LANG`,
`LC_ALL`, `TZ`, the `env` of the configuration and:

| Variable | Content |
|---|---|
| `MODBUS_UNIT`, `MODBUS_POINT`, `MODBUS_TABLE`, `MODBUS_ADDRESS` | the point |
| `MODBUS_VALUE` | `on-write` only: the written value |

An `on-write` program also gets one JSON object on standard input: `unit`, `point`, `table`, `address`, `value`,
`items`.

## Writes

A write is accepted only when `--allow-write` or `--allow-write-role` allows the master and each address is writable.

| Case | Answer to the master |
|---|---|
| a value outside `min` and `max` | exception 03 |
| a part of a value that has `on-write`, `min` or `max` | exception 03 |
| the `on-write` program fails or runs too long | exception 04; the value does not change |

One write to several points runs their programs in order of the configuration. When one fails, the programs before it
have run. Written values are lost when `serve` stops. A reload keeps the value of a point that did not change.

The time-out of the master must be longer than the time of the `on-write` program.

## Metrics

`--metrics 127.0.0.1:9464` serves `GET /metrics` in the Prometheus text format. The names start with
`modbus_serve_`. The endpoint has no authentication and no encryption.

This computer can always read the metrics. An address that is not loopback needs `--metrics-allow-from`. Name each
client, or its network, such as `192.0.2.30` or `192.0.2.0/24`, at most 32. Every other client gets the status 403.

The endpoint serves 8 clients at the same time. For one more client, it closes the client that waited longest.
A client has 10 seconds to send its request and to take the answer. Each answer closes its connection.

## Check

`--check` reads each `exec`, `file` and `http` source once. Exit code 0: all gave a value. 6: some failed. 2: the file
is not valid. With `-o json`, the schema is `modbus-cli/serve-check/1`.
