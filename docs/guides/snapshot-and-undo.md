# Keep and restore the values of a device

## Take a snapshot

1. With a point map: `modbus --site plant snapshot --to before.json`.
2. Without one: `modbus --tcp 192.0.2.10 -u 1 snapshot --range hr:0-99 --range coil:0-15 --to before.json`.

## See what changed

- Against the device now: `modbus --site plant diff before.json --live`.
- Between two snapshots: `modbus diff before.json after.json`.

## Write the values back

1. See the writes: `modbus --site plant restore before.json --dry-run`.
2. Run: `modbus --site plant restore before.json`.

Only coils and holding registers are written, and only those that differ.

## Undo your own changes

1. List them: `modbus audit log`.
2. Undo the last session: `modbus --site plant undo`.
3. Or one session: `modbus --site plant undo --session 1a2b3c4d`.

`undo` uses the same target as the changes. An item that something else changed since stays as it is.

## Simulate the device

`modbus sim --from before.json` answers with the values of the snapshot.
