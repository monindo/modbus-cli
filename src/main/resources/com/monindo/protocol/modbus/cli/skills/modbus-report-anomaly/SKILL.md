---
name: modbus-report-anomaly
description: "Collect what is needed to report a Modbus device or library problem: a probe report and an anomaly line. Use it when a device answers in an unexpected way or the command reports an invalid frame."
license: MIT-0
compatibility: "Needs the modbus command."
metadata:
  modbus-cli-version: "@modbus-cli-version@"
---

# Report a problem

```bash
modbus --read-only --tcp 192.0.2.10 -u 1 probe -o json
modbus --read-only --anomaly-reports --tcp 192.0.2.10 -u 1 read hr:0
```

1. Show the human both texts before anything leaves the computer. Numbers stay in them.
2. A line that says `possible security issue in the library` must not go to a public issue.
3. The human opens the issue: form "Protocol anomaly" of modbus-java-client. Do not post it yourself.
