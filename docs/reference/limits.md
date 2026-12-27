# Limits

This page lists the limits of `modbus` and their defaults. A command that reaches a limit says so: it
does not cut a result without a message. Where a range is given, an option can change the limit.
`modbus describe` gives the same table in JSON. `modbus describe --output md --page limits` writes this
page.

| Item | Default | Range |
|---|---|---|
| `--timeout` (time to wait for an answer) | 1s | 100ms to 60s |
| `--retries` (reads only; a write is sent once) | 0 | 0 to 5 |
| points of one `read` or `watch` | 1000 | fixed |
| items of one `dump` | as given | 1 to 65536 |
| units of one `scan units` | 1-247 | 0 to 255 |
| requests of one `scan addresses` | as needed | at most 5000 |
| pause between two requests of a scan | 20 ms | 0 to 10 s |
| `watch --poll` | 1s | 100ms to 1d |
| points of one point map | 10000 | fixed |
| size of a configuration file | 1 MiB | fixed |
| audit trail | 10 MiB, 5 old files | fixed |
| items of one `snapshot` | as given | 1 to 65536 |
| size of a snapshot file | 8 MiB | fixed |
| points of one `serve` configuration | 10000 | fixed |
| `serve` source `every` | 10s | 500ms to 1d |
| `serve` `exec` timeout | 5s | 100ms to 10m |
| `serve` `http` timeout | 10s | 100ms to 10m |
| `serve` `on-write` timeout | 2s | 100ms to 30s |
| programs and requests of `serve` at the same time | 4 | 1 to 64 |
| output of a `serve` source, one line of standard input | 64 KiB | fixed |
| jobs of the page of `ui` at the same time | 8, and 50 that ended | fixed |
| open pages of one `ui` | 4 | fixed |
| `ui --idle` (stop without an open page or a job) | no limit | 10s to 30d |
| last devices that `ui` keeps | 8 | fixed |
| events of one job of the page | 10000 or 16 MiB; the oldest go | fixed |
| one uploaded file, all files of the page | 8 MiB, 64 MiB | fixed |
| recording of one watch of the page | 32 MiB | fixed |
| time to answer a change in the page, before it means no | 5 minutes | fixed |
| time of one job of the page, without the servers | 24 hours | fixed |
