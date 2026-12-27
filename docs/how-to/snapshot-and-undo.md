# Keep and restore the values of a device

## Take a snapshot

1. With a point map: `modbus --site plant snapshot --file before.json`.
2. Without one: `modbus --tcp 192.0.2.10 -u 1 snapshot --range hr:0-99 --range coil:0-15 --file before.json`.

## See what changed

- Against the device now: `modbus --site plant diff before.json --live`.
- Between two snapshots: `modbus diff before.json after.json`.

## Write the values back

1. See the writes: `modbus --site plant restore before.json --dry-run`.
2. Run: `modbus --site plant restore before.json`.

Only coils and holding registers are written, and only those that differ.

If the device has only function 06 (`register-writes: single`), `restore` writes the registers one by one. It does this
only for points of one register in the point map of the snapshot. It refuses other registers that follow each other,
because they can be one long value.

## Undo your own changes

1. List them: `modbus audit log`.
2. Undo the last session: `modbus --site plant undo`.
3. Or one session: `modbus --site plant undo --session 1a2b3c4d`.

`undo` uses the same target as the changes. An item that something else changed since stays as it is. `undo` writes
each item straight back to its value before the session. It does not send the values in between.

A write that got no answer can have changed the device or not. `undo` looks at the value that the device holds to decide.

## Simulate the device

`modbus sim --from before.json` answers with the values of the snapshot.
