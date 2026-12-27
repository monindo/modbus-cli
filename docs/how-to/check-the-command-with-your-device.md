# Check the command with your device

Use this guide to see how `modbus` works with a device on your test bench, and to send us the result. We test the command
against third-party software. Your report shows how it works with a real device.

| Command | What it does to the device |
|---|---|
| `probe` | Reads only |
| `probe-write` | Writes other values to the points that you name, then puts back the values from before. **The values change.** |

Do not use them on an installation in production.

## Run the read checks

1. Run the checks on one unit:

   ```bash
   modbus --read-only --tcp 192.0.2.10 -u 1 probe
   ```

2. A device does not list its registers. To check yours, name them, or use a [site profile](use-a-site-profile.md) with a
   point map:

   ```bash
   modbus --read-only --tcp 192.0.2.10 -u 1 probe --range hr:0-99 --range coil:0-15
   modbus --read-only --site bench probe
   ```

Some devices clear a counter or an event when it is read. Leave out such addresses.

If the device has file records or a queue, add `--file-record 4:0:2` or `--fifo 100` with your numbers.

| Outcome | Meaning |
|---|---|
| `pass` | The answer is one that the standard permits. |
| `variant` | The device does it in another way, and the command works with it. |
| `fail` | A difference to look at, in the device or in the command. |
| `not-applicable` | The device does not have the function. Many TCP devices do not have the serial line functions. |
| `no-answer` | No answer, or the connection closed. |

## Compare ten values

A `pass` says that the answer is valid. It does not say that the value is right.

3. Read ten values: `modbus --read-only --site bench read`.
4. Compare them with a tool that you trust, or with the display of the device. A wrong word order gives a wrong number:
   see [Make a point map](make-a-point-map.md).

## Run the write checks

Do this only on a test bench, with values that move no equipment.

5. List the points that can be written. This sends nothing: `modbus --site bench probe-write`.
6. Choose the points. See each request before it is sent:

   ```bash
   modbus --site bench probe-write --point setpoint --dry-run
   modbus --tcp 192.0.2.10 -u 1 probe-write --range hr:10-11 --range coil:0 --dry-run
   ```

   With `--range`, each register is a value of its own. If a value has several registers, use `--point`.

7. Run the same command without `--dry-run`. Read the plan, then answer the question.

If a line starts with `NOT PUT BACK`, the value from before is not in the device. The line gives the value and the reason.
Look at the device, then use `modbus undo`. If the line says that the run did not write the present value, the device can have
rounded or limited it. `undo` leaves such a value: write the value from before yourself.

If the report has `late-write` with `variant`, the device did a write after the time limit. Give a longer `--timeout` in your
commands.

If the report says `register-writes` is `single` or `multiple`, give that value to `--register-writes` in your commands.

## Send the report

8. Open the JSON file and read it. It holds the address, the names and the values of the device. If something must stay
   private, do not send the file.
9. Send the file to [dev@monindo.com](mailto:dev@monindo.com), **also when every check passes**. Do not change it. Write in the
   e-mail:
   - the vendor, the model and the firmware of the device, if the report does not have them;
   - the serial adapter or the converter, if there is one;
   - the result of the ten values, and the tool that you compared with.

The command sends nothing itself. Do not put the report in a public issue.

## Related

- [Output](../reference/output.md): the fields of the reports.
- [Safety rules](../explanation/safety.md): what `probe-write` refuses.
