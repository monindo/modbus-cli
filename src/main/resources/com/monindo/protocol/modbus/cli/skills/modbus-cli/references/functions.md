# Other Modbus functions

## Diagnostics

For serial line devices. Many TCP devices do not have them.

```
modbus --serial /dev/ttyUSB0 -u 1 --read-only diag echo
modbus --serial /dev/ttyUSB0 -u 1 --read-only diag counters
modbus --serial /dev/ttyUSB0 -u 1 --read-only diag status
modbus --serial /dev/ttyUSB0 -u 1 diag control --action clear-counters --dry-run
```

`diag control` changes the device: `restart`, `listen-only`, `clear-counters` or `clear-overrun`. A device in listen
only mode answers nothing until its communication restarts.

## FIFO queue and file records

```
modbus --tcp 192.0.2.10 -u 1 --read-only fifo 100
modbus --tcp 192.0.2.10 -u 1 --read-only file get 1 0 10
modbus --tcp 192.0.2.10 -u 1 file put 1 0 7 8 --dry-run
```

`file get` takes the file number, the first record and the number of registers. `file put` changes the device.

## Device-maker functions

```
modbus --tcp 192.0.2.10 -u 1 raw 65 0102 --dry-run
```

`raw` sends a function code of 65 to 72 or 100 to 110. `modbus` cannot know what it changes, and cannot undo it. Send
it only when the human gives the code and the data, with their approval.
