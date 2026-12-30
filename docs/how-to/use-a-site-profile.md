# Use a site profile

A site profile keeps the target, the safety settings and the point map of an installation, so that you do not give
them in every command.

1. Add the profile with the options that it must keep:

   ```
   modbus --tcp 192.0.2.10 --unit 1 --timeout 2s site add plant
   ```

2. Make it the default:

   ```
   modbus site use plant
   ```

3. Import the point map:

   ```
   modbus map import points.csv
   ```

4. Use the names:

   ```
   modbus read
   modbus watch supply-temp --duration 1m
   ```

To use another site for one command, add `--site NAME`, or set `MODBUS_SITE`.

To have no default site again, use `modbus site use --none`. The page of `modbus ui` then asks for the site at each
start.

## Describe the site and its units

A description helps you to find a site in a long list. Units behind one address can have names:

```
modbus site set plant --description "Boiler house, second floor" --device 1=boiler --device 2=meter
```

An empty text or an empty name removes it: `--device 2=`. `modbus site list` shows the descriptions.

## Make a site read-only

Add `--read-only` to `site add`. Then each change is refused. Only an edit of the profile file removes the lock.

## Keep the write functions of a device

If the device has only function 16 to write registers, add `--register-writes multiple` to `site add`. If it has only
function 06, add `--register-writes single`. All commands that write registers then use the function of the device.

For a profile that exists, use `site set`:

```
modbus --register-writes multiple site set plant
```

## Change the settings later

`site set` changes `--unit`, `--timeout`, `--retries`, `--register-writes`, the description and the names of the units.
The points, the comments and the rest of the file stay:

```
modbus --timeout 5s --retries 1 site set plant
```

## Edit the file

`modbus site show plant` prints the settings. The [configuration reference](../reference/configuration.md) describes
each key of the file.
