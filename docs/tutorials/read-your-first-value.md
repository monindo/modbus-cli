# Read your first value

In this lesson you start a simulated device, read it, give its registers names, and write a value. You need Java 21
or later and the self-contained jar of `modbus-cli`. No Modbus device is necessary.

On macOS or Linux, make a short name for the jar:

```
alias modbus='java -jar /path/to/modbus-cli-VERSION-all.jar'
```

On Windows, install the command as the [README](../../README.md#windows) shows. You then need no alias.

## 1. Start a simulated device

In a first terminal, start the built-in boiler room. It accepts writes from this computer only:

```
modbus sim --allow-write 127.0.0.1
```

It prints the number of points and the address `127.0.0.1:1502`. Leave it running.

## 2. Ask the device who it is

In a second terminal:

```
modbus --tcp 127.0.0.1:1502 -u 1 identify
```

`-u 1` is the unit id. Behind a gateway, the unit id chooses the device.

## 3. Read a value

The supply temperature is in input register 0, in tenths of a degree:

```
modbus --tcp 127.0.0.1:1502 -u 1 read ir:0 --type int16 --scale 0.1
```

Modbus carries no types and no units. You give them, or a point map gives them.

## 4. Make a point map

Write this file as `boiler.csv`:

```
name,unit,address,type,length,order,scale,offset,measure
supply-temp,1,ir:0,int16,,,0.1,,degC
pressure,1,ir:2,uint16,,,0.01,,bar
setpoint,1,hr:0,int16,,,0.1,,degC
pump,1,coil:0,bool,,,,,
```

Then save the target and the map in a site profile:

```
modbus --tcp 127.0.0.1:1502 site add boiler
modbus site use boiler
modbus map import boiler.csv
modbus read
```

`read` without a name reads every point of the map.

## 5. Change a value

Show first what the change would do:

```
modbus write setpoint 55 --dry-run
```

Then send it. `modbus` asks you to confirm:

```
modbus write setpoint 55
modbus read setpoint
```

## 6. Follow the values

```
modbus watch supply-temp pressure --duration 30s
```

Each line is a change. Stop the simulator with Ctrl+C.

## Next

- [Make a point map](../how-to/make-a-point-map.md) for your own device.
- [Safety](../explanation/safety.md) before you write to real equipment.
