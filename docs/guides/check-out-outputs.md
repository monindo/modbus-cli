# Check out the points of an installation

`modbus checkout` commands each point, waits for the expected value, and writes the values before back.

## Write the plan

```yaml
defaults: {settle: 30s, tolerance: 0.5}
points:
  - name: Heating valve
    command: {point: valve-command, value: 50}
    expect: {point: valve-position, min: 45, max: 55}
  - name: Outside temperature
    read: {point: outside-temperature}
    expect: {min: -30, max: 50}
```

## Run it

1. See the commands: `modbus --site plant checkout plan.yaml --dry-run`.
2. Tell the operator. The commands move equipment.
3. Run: `modbus --site plant checkout plan.yaml --report checkout.html --junit checkout.xml`.

The values are written back at the end, also after a failure and on Ctrl+C. Nothing can write them back when the
process is killed or the computer stops: then use `modbus undo`.

See [the plan format](../reference/checkout-plan.md).
