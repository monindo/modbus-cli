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

## When the connection fails

The error and `doctor` say why the TLS handshake failed:

| The error says | What to do |
|---|---|
| the certificate of the server is not trusted | Give the authority that signed it in `ca`. |
| the certificate of the server is for another name | Use a name or address that the certificate holds. |
| ... has expired, or is not valid yet | Check the clock of this computer, then renew the certificate. |
| the TLS handshake failed | Read the reason in brackets. Check the certificates of both sides. |

A server can also refuse your certificate. Some servers then close the connection only at the first request.

The default port is 802. `modbus sim` speaks TLS when you give it `--tls-files`.

Protect the key file: only you must be able to read it.
