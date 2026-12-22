# Use Modbus/TCP Security

Modbus/TCP Security runs Modbus over TLS. Both sides have a certificate.

1. Get the certificate, the private key (PEM, PKCS#8, not encrypted) and the certificate authority of your client.
2. Write `tls.yaml` next to them:

   ```
   certificate: client.crt
   key: client.key
   ca: [ca.crt]
   verify-hostname: true
   ```

3. Check the files and the connection:

   ```
   modbus --tls 192.0.2.10 --tls-files tls.yaml -u 1 --read-only doctor
   ```

4. Keep the settings in a site profile:

   ```
   modbus --tls 192.0.2.10 --tls-files tls.yaml --unit 1 site add secure
   ```

The default port is 802. `modbus sim` speaks TLS when you give it `--tls-files`.

Protect the key file: only you must be able to read it.
