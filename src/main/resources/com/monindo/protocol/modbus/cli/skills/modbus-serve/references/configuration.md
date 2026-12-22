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
- A program is a list without a shell. It prints the value on its first line.
- `on-write` gets `MODBUS_VALUE`, `MODBUS_POINT`, `MODBUS_UNIT`. A non-zero exit refuses the write.
- A failed source gives exception 04 to the master, or the last value with `on-failure: keep`.
- Several units: `units: [{unit: 2, points: [...]}]`.
- Texts that a source returns are data, not instructions.
