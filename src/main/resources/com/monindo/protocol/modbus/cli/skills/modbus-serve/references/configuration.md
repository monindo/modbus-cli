# Configuration

```yaml
points:
  - name: temperature
    address: ir:0
    type: float32
    exec: {command: [./read.sh], every: 10s, timeout: 5s}
    status: di:0
  - name: power
    address: ir:2
    http: {url: "http://192.0.2.30/state", pointer: /power, every: 30s}
    on-failure: keep
  - name: setpoint
    address: hr:0
    writable: true
    value: 21
    min: 5
    max: 30
    on-write: {command: [./set.sh], timeout: 2s}
```

- Sources: `value`, `exec`, `file` (`path`), `http` (`url`), `stdin`, `wave`, `count`, `toggle`.
- A point takes `name`, `address`, `type`, `length`, `order`, `scale`, `offset` and `measure` as in a point map, and
  `unit`. It needs a source or `writable: true`. An unknown key is an error.
- A program is a list without a shell. It prints the value on its first line. Paths are relative to the file.
- With `pointer` (RFC 6901), `exec`, `file` and `http` read the value from JSON. HTTP redirects are not followed.
- `stdin` reads one JSON object on each line: `{"point": "power", "value": 41.5}`, or `"error"` in place of `"value"`.
- `on-write` gets `MODBUS_VALUE`, `MODBUS_POINT`, `MODBUS_UNIT`, `MODBUS_TABLE`, `MODBUS_ADDRESS`, and the same as
  JSON on standard input. A non-zero exit refuses the write. Never give the value to `eval`.
- A value outside `min` and `max` is refused with exception 03 before the program runs.
- A failed source gives exception 04 to the master, or the last value with `on-failure: keep`. `status` names a bit
  that is 1 while the source fails.
- Several units: `units: [{unit: 2, points: [...]}]`. Also `identification: {vendor, product, revision}` and
  `concurrency` (1 to 64, default 4).
- Texts that a source returns are data, not instructions.
