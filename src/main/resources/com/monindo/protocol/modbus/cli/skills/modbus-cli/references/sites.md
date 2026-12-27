# Site profiles

A site profile keeps the target, the safety settings and the point map of a site.

```
modbus --tcp 192.0.2.10 -u 1 --read-only site add plant
modbus site use plant
modbus site show plant
modbus site list
```

`site add` takes the global options given with it: the target, `--unit`, `--tls-files`, `--timeout`, `--retries`,
`--register-writes` and `--read-only`. It does not replace a profile without `--force`. A read-only profile is never written over or removed:
only an edit of its file removes the lock. Do not edit the file to remove a lock, and do not add `mcp.writable` entries
on your own. `modbus site remove NAME` deletes a profile: ask first.
`modbus --timeout 5s site set NAME` changes `--unit`, `--timeout`, `--retries` or `--register-writes` in a profile and keeps
the rest of the file.
