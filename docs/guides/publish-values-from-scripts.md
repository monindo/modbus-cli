# Publish values from scripts and files

This guide makes `modbus serve` answer a Modbus master with values that your programs give.

## Write the configuration

```yaml
identification: {vendor: Example, product: Gateway}
points:
  - name: flow-temperature
    address: ir:0
    type: float32
    measure: degC
    exec: {command: [./read-flow.sh], every: 10s}
    status: di:0
  - name: setpoint
    address: hr:0
    scale: 0.1
    writable: true
    value: 21
    min: 5
    max: 30
    on-write: {command: [./set-setpoint.sh]}
```

The `exec` program prints the value on its first line:

```sh
#!/bin/sh
cat /sys/class/thermal/thermal_zone0/temp
```

The `on-write` program gets the new value in `MODBUS_VALUE`:

```sh
#!/bin/sh
printf '%s\n' "$MODBUS_VALUE" > /var/lib/boiler/setpoint
```

## Check it

1. Run `modbus serve serve.yaml --check`. Each source runs once. No `on-write` program runs.
2. Correct each error.

## Run it

1. Start the server: `modbus serve serve.yaml --listen 192.0.2.10:1502 --allow-from 192.0.2.0/24`.
2. To let one master write, add `--allow-write 192.0.2.20`.
3. Read a value from another terminal: `modbus --tcp 192.0.2.10:1502 read ir:0 --type float32`.

Without `--listen`, the server answers this computer only.

## Change it while it runs

1. Start with `--watch-config`, or send SIGHUP after each change.
2. Read the messages. A file with an error is refused and the old configuration stays.

A change of the unit ids needs a restart.

## See also

- [Run `serve` as a service](run-serve-as-a-service.md)
- [Configuration of `serve`](../reference/serve-configuration.md)
