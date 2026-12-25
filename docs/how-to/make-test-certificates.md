# Make certificates for a test

Modbus/TCP Security needs a certificate on each side. A client certificate can name a role.

1. Make an authority, a server certificate and two client certificates:

```bash
modbus tls cert certs --server localhost --server 127.0.0.1 --client operator=operator --client viewer
```

2. Start a simulated device that lets the role `operator` write:

```bash
modbus --tls-files certs/server-tls.yaml sim --listen 127.0.0.1:1802 --allow-write-role operator
```

3. In another terminal, write as the operator:

```bash
modbus --tls localhost:1802 --tls-files certs/operator-tls.yaml -u 1 write hr:0 7
```

The same command with `viewer-tls.yaml` gets exception 1.

To add a certificate later, run `tls cert` again with the same directory: it uses the same authority.

These certificates are for tests. `ca-key.pem` is not encrypted: for a plant, use the authority of your site.
