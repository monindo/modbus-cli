# Report a protocol anomaly

Use this guide when a command reports a frame that is not valid.

1. Run the command again with `--anomaly-reports`:
   `modbus --anomaly-reports --tcp 192.0.2.10 -u 1 read hr:0`.
2. Keep the line that starts with `Modbus anomaly report`. Read it: numbers such as registers and values stay in it.
3. If the line says `possible security issue in the library`, do not open an issue. Follow the security policy.
4. Open an issue with the form "Protocol anomaly" of modbus-java-client, and paste the line.

Do not put a report of `probe` or `probe-write` in an issue: it holds the address and the values of your device. Send it by
e-mail: see [Check the command with your device](check-the-command-with-your-device.md).
