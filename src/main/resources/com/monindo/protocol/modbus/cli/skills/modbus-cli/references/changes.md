# Snapshots, restore and undo

A snapshot holds the items of the point map, or of ranges. Taking one only reads.

```
modbus --site plant --read-only snapshot --to before.json
modbus --tcp 192.0.2.10 -u 1 --read-only snapshot --range hr:0-99 --range coil:0-15 --to before.json
modbus --site plant --read-only diff before.json --live
modbus diff before.json after.json
```

`restore` writes the coils and holding registers of a snapshot that differ from the device. Inputs are not written.

```
modbus --site plant restore before.json --dry-run
modbus --site plant restore before.json
```

`undo` writes back what one session changed, by default the last one. It uses the audit trail of this computer and the
same target. An item that something else changed since stays as it is, with exit code 6. `undo` does not undo file
records, device-maker functions, diagnostic actions or writes forwarded by `gateway run`.

```
modbus --site plant audit log
modbus --site plant undo --dry-run
modbus --site plant undo --session 1a2b3c4d
```

For a device with only function 06 or only function 16, give `--register-writes single` or `multiple` to `restore` and
`undo` too, or keep it in the site profile. With `single`, they refuse several registers that can be one long value,
with exit code 2. Tell the human: do not write the registers one by one.

After a `probe-write` that the human ran, a line `NOT PUT BACK` names a value that is still changed. `undo`
can put it back, but not when the device rounded the value: tell the human which value to write.

`restore` and `undo` change the device. Show the dry run and ask for approval first.
