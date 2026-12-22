# Connect on a serial line

## With a serial port of this computer

1. Find the port, such as `/dev/ttyUSB0`, `/dev/cu.usbserial-1` or `COM3`.
2. Set the line settings as on the devices. The defaults are RTU, 19200 bit/s, even parity, 8 data bits, 1 stop bit:

   ```
   modbus --serial /dev/ttyUSB0 --baud 9600 --parity none -u 3 --read-only read hr:0
   ```

3. For an RS-485 adapter that does not switch the direction by itself, add `--half-duplex rts` or `driver`.

Only one master can be on the line. Stop the other master first.

## Through a converter

A converter that carries the serial frames over the network:

```
modbus --rtu-tcp 192.0.2.20:4001 -u 3 --read-only read hr:0
modbus --rtu-udp 192.0.2.20:4001 -u 3 --read-only read hr:0
```

A gateway that speaks Modbus TCP is a normal TCP target: use `--tcp`.

## Find the devices of a line

```
modbus --serial /dev/ttyUSB0 --read-only scan units --units 1-32
```

A line is slow: keep the range small.

## Broadcast

A write to unit 0 goes to every device of the line, and no device answers. The confirmation says so.
