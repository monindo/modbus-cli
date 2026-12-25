# Forward clients to a target

`modbus gateway run` is a Modbus TCP server. It sends each request to the same unit id of the target.

## A serial line on the network

```bash
modbus --serial /dev/ttyUSB0 --baud 19200 gateway run --listen 0.0.0.0:1502 --units 1-10 \
  --allow-from 192.168.1.0/24
```

Every write is refused.

## Permit writes

Add `--allow-write` with the address of each client that may write:

```bash
modbus --serial /dev/ttyUSB0 gateway run --listen 0.0.0.0:1502 --units 1-10 \
  --allow-from 192.168.1.0/24 --allow-write 192.168.1.20
```

The audit trail gets one line for each forwarded write. `modbus undo` does not undo them: the gateway does not read
the values before.

## Serve Modbus/TCP Security

Give the certificate of the server with `--listen-tls server-tls.yaml`, and the roles that may write with
`--allow-write-role`. `--tls-files` stays for the target.

## What the gateway answers

| Case | Answer to the client |
|---|---|
| The target answers an exception | the same exception |
| The target does not answer | exception 11 |
| The connection to the target is lost | exception 10 |

Functions 1 to 6, 15, 16, 20 to 24 and 43/14 are forwarded. Functions 7, 8, 11, 12, 17 and functions of a device maker
are refused. Unit 0 is not forwarded.
