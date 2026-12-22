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
```

3. Show the plan and the dry run:

```bash
modbus --site plant checkout plan.yaml --dry-run
```

4. Run it only when the human says so. Never add `--yes` on your own.

```bash
modbus --site plant checkout plan.yaml --report checkout.html --junit checkout.xml
```

5. Report failures and every value that was not written back.
