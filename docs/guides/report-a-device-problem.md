# Report a problem with a device

1. Run `modbus --tcp 192.0.2.10 -u 1 probe -o json > probe.json`.
2. Read the file. It holds the identification of the device and how it answered each read. It holds no values and no
   network address.
3. If a command reports a frame that is not valid, run it again with `--anomaly-reports` and keep the line.
4. Open an issue with the form "Protocol anomaly" of modbus-java-client, and paste both.
