# Configuration

## Directories

| System | Configuration | State (audit trail, memory of the page) |
|---|---|---|
| Linux | `~/.config/modbus` | `~/.local/state/modbus` |
| macOS | `~/Library/Application Support/modbus` | `~/Library/Application Support/modbus/state` |
| Windows | `%APPDATA%\modbus` | `%LOCALAPPDATA%\modbus\state` |

On Linux, `XDG_CONFIG_HOME` and `XDG_STATE_HOME` apply.

## Environment variables

| Variable | Effect |
|---|---|
| `MODBUS_CONFIG_DIR` | the configuration directory |
| `MODBUS_STATE_DIR` | the state directory |
| `MODBUS_SITE` | the site, when `--site` is not given |
| `MODBUS_READ_ONLY` | `1` or `true` refuses every change |

## Site profile

`<configuration>/sites/<name>.yaml`. Each key is optional. An unknown key is an error.

```yaml
description: Boiler house, second floor
target: {tcp: "192.0.2.10:502"}   # or tls, serial, rtu-tcp, ascii-tcp, rtu-udp
unit: 1
devices: {1: boiler, 2: meter}
read-only: false
timeouts: {request: 2s, retries: 1}
register-writes: both             # or single, multiple
tls:
  certificate: client.crt
  key: client.key
  ca: [ca.crt]
  verify-hostname: true
points:
  - {name: supply-temp, address: "ir:0", type: int16, scale: 0.1, measure: degC}
points-file: points.csv
mcp:
  writable:
    - {point: setpoint, min: 15, max: 25}
```

`description` is one line of at most 200 characters, without control characters. `devices` gives a name to units behind
the address, from 0 to 255. A name follows the rules of a site name: letters, digits, `.`, `-` and `_`. The two keys
are for people: they change no request.

`register-writes` gives the functions that the device has to write holding registers. It applies to `write`, `undo`,
`restore`, `checkout` and the `write` tool of `mcp`. `--register-writes` wins over it.

| Value | The device has | One register | Several registers |
|---|---|---|---|
| `both`, the default | 06 and 16 | function 06 | function 16 |
| `single` | 06 only | function 06 | refused, exit code 2, nothing is sent |
| `multiple` | 16 only | function 16 | function 16 |

`gateway run` ignores it: it sends the function that its client used. Coils and `mask-write` do not use it.
`probe-write` ignores it too: it tries functions 06 and 16, and reports the value to give.

With `serial`, the target also takes `mode`, `baud`, `parity`, `data-bits`, `stop-bits` and `half-duplex`. Relative
paths start at the directory of the profile. The points that `modbus map import` adds are in
`sites/<name>.points.csv`.

## Memory of the page

`<state>/ui.json` keeps what the page of `modbus ui` needs at the next start. Only your user can read it.

| Key | Content |
|---|---|
| `schema` | `modbus-ui-memory/1` |
| `theme` | `dark` or `light` |
| `help` | whether the help panel is open |
| `live` | the interval of **Live** |
| `lastSite` | the name of the last site |
| `recent` | the last 8 sites and devices: the name, the address and the options of a device without a site, the time, and the last place in the page |

The file names the sites that you work at. It never holds a key, a password, a certificate or a value of a device.
`modbus` sends it to nobody. **Forget the last sites and devices**, in **Settings**, **This session**, empties the list.
A file that is not valid counts as empty, and the page says so. You can delete the file when the page does not run.

## Point map columns

`name`, `unit`, `address`, `type`, `length`, `order`, `scale`, `offset`, `measure`, `bit`. A file with another column gives no point.
A name and a unit of measure have at most 64 characters. The value of a point is
`raw * scale + offset`. Types: `bool`, `int16`, `uint16`, `int32`, `uint32`, `int64`, `uint64`, `float32`, `float64`, `string`.
Orders: `abcd`, `cdab`, `badc`, `dcba`.

`bit` reads one bit of a register: 0 is the lowest bit, 15 the highest. The order of the bytes applies first. A `bool`
of a register without `bit` is on when the register is not 0. `modbus` does not write a `bool` of a register, and a file
of `modbus sim` or `modbus serve` cannot have one: use the whole register, or `modbus mask-write`.

## Simulation file

`modbus sim --file FILE`:

```yaml
unit: 1
identification: {vendor: ACME, product: P1, revision: "1"}
points:
  - {name: temp, address: "ir:0", type: int16, scale: 0.1, wave: {min: 18, max: 24, period: 60s}}
  - {name: energy, address: "ir:10", type: uint32, count: {step: 1, every: 1s}}
  - {name: alarm, address: "di:0", toggle: 20s}
  - {name: setpoint, address: "hr:0", value: 21, writable: true}
```

A point takes the keys of the point map. Only the addresses of the points exist: a read of another one gets
exception 2.
