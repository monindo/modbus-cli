# Explore a target in a web browser

1. Start the explorer: `modbus --site plant ui`, or `modbus --tcp 192.0.2.10 ui`.
2. Open the address that it prints. The address holds the key of the session: do not share it.
3. Find units, read the points of the map, or read a range.
4. To write, press **Write**, give the value, then confirm the change that the page shows.
5. Stop with Ctrl+C.

The explorer listens on this computer only. To use it from another computer, use an SSH tunnel:

```sh
ssh -L 8080:127.0.0.1:8080 user@gateway-computer
```

Start it there with `modbus --site plant ui --listen 127.0.0.1:8080`.

A read-only site, or `--read-only`, removes the **Write** buttons. Each write goes to the audit trail as `ui`.
