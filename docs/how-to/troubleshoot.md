# Find why a device does not answer

1. Run the checks with the target that fails. Each failure has a fix. For TLS, see [Use Modbus/TCP Security](use-modbus-tls.md):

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

6. Exception 1 (illegal function) to a write: the device refuses writes from this computer, or it does not have the
   function. Some devices have only function 06 or only function 16 to write registers. Read the manual of the device.
   Then give `--register-writes single` for 06 only, or `multiple` for 16 only:

   ```
   modbus --tcp 192.0.2.10 -u 1 --register-writes multiple write hr:100 5
   ```

   To keep the setting, see [Use a site profile](use-a-site-profile.md#keep-the-write-functions-of-a-device).
7. Wrong number: check the type, the word order, the scale, and whether addresses count from 0 or from 1.

`--verbose` shows each request. `--anomaly-reports` writes one JSON line for each protocol fault of a device. It can
hold bytes of your traffic: read it before you send it to anybody.
