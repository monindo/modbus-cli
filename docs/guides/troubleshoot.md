# Find why a device does not answer

1. Run the checks with the target that fails. Each failure has a fix:

   ```
   modbus --tcp 192.0.2.10 -u 1 --read-only doctor
   ```

2. No connection: check the address, the port and the firewall. Some devices accept one or two clients only.
3. No answer: the unit id can be wrong. Ask which units answer:

   ```
   modbus --tcp 192.0.2.10 --read-only scan units --units 1-20
   ```

4. Serial line: check the speed, the parity, the stop bits, the wiring and the termination.
5. Exception 2 (illegal data address): find which addresses exist:

   ```
   modbus --tcp 192.0.2.10 -u 1 --read-only scan addresses --table hr --to 500
   ```

6. Wrong number: check the type, the word order, the scale, and whether addresses count from 0 or from 1.

`--verbose` shows each request. `--anomaly-reports` writes one JSON line for each protocol fault of a device. It can
hold bytes of your traffic: read it before you send it to anybody.
