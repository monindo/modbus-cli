---
name: modbus-commissioning
description: "Write and run a checkout plan with the modbus command: command outputs, check the feedback, write the values back and give a report. Use it for commissioning or point-to-point tests."
license: MIT-0
compatibility: "Needs the modbus command."
metadata:
  modbus-cli-version: "@modbus-cli-version@"
---

# Commissioning checkout

A checkout moves equipment. The human decides what may be commanded.

1. Ask which outputs, which values are safe, and which feedback proves each one.
2. Write the plan:

```yaml
points:
  - name: Pump
    command: {point: pump-command, value: "on"}
    expect: {point: pump-running, value: "on"}
    settle: 30s
  - name: Outside temperature
    read: {point: outside-temperature}
    expect: {min: -30, max: 50}
```

Optional keys: `site` (another site is refused), `defaults: {settle, tolerance}`. A `point` is a name of the map or an
address such as `hr:100`.

3. Show the plan and the dry run:

```bash
modbus --site plant checkout plan.yaml --dry-run
```

   If the device has only function 06 or only function 16, add `--register-writes single` or `multiple`, or keep it in
   the site profile. The option applies to the commands and to the values that are written back.

4. Run it only when the human says so. Without a terminal it needs `--yes`: add it only after they approve this plan.

```bash
modbus --site plant checkout plan.yaml --report checkout.html --junit checkout.xml
```

5. Report failures and every value that was not written back. Exit code 6 means that a point did not pass or a value
   was not written back. The values are written back also after a failure and on Ctrl+C. When the process was killed,
   use `modbus undo --dry-run` and ask before you run it.
