# Run serve as a service

## With systemd

1. Put the jar in `/opt/modbus/` and the configuration in `/etc/modbus/`.
2. Make a user without a shell: `useradd --system modbus`.
3. Write `/etc/systemd/system/modbus-serve.service`:

```ini
[Unit]
Description=Modbus server for local values
After=network-online.target
Wants=network-online.target

[Service]
User=modbus
ExecStart=/usr/bin/java -jar /opt/modbus/modbus.jar serve /etc/modbus/serve.yaml \
  --listen 192.0.2.10:1502 --allow-from 192.0.2.0/24
ExecReload=/bin/kill -HUP $MAINPID
Restart=on-failure
SuccessExitStatus=143
NoNewPrivileges=true
ProtectSystem=strict
ProtectHome=true
PrivateTmp=true

[Install]
WantedBy=multi-user.target
```

4. Run `systemctl enable --now modbus-serve`.

Port 502 needs a privilege. Add `AmbientCapabilities=CAP_NET_BIND_SERVICE`, or keep a port above 1023.

A script that writes files needs `ReadWritePaths=` for their directory.

## Collect the metrics

1. Add `--metrics 127.0.0.1:9464` after `serve` in `ExecStart`.
2. Read the metrics: `curl -s http://127.0.0.1:9464/metrics`.

To read them from another computer, give an address of a management network and name the client:
`--metrics 192.0.2.10:9464 --metrics-allow-from 192.0.2.30`. An address can be forged: this list does not replace a
network that you trust. See [Metrics](../reference/serve-configuration.md#metrics).

## In a container

The image has the `modbus` command and a Java runtime. It runs `serve /etc/modbus/serve.yaml` as user 10001.

### Get the image

Pull it. Replace `X.Y.Z` with a version. A tag exists only for the versions that were released with an image:

```
docker pull rg.fr-par.scw.cloud/monindo-public/modbus-cli:X.Y.Z
docker tag rg.fr-par.scw.cloud/monindo-public/modbus-cli:X.Y.Z modbus-serve
```

The second command gives it the short name that this guide uses.

As an alternative, build it from the source. You need a JDK 21 and Maven:

1. Build the self-contained jar ([how](../../README.md#build)).
2. Build the image: `container/build.sh`. Its name is `modbus-serve`.

### Start it

1. Put `serve.yaml` and its scripts in a directory, such as `conf`. User 10001 of the container must be able to read
   them.
2. Check the file:

```
docker run --rm -v "$PWD/conf:/etc/modbus:ro" modbus-serve serve /etc/modbus/serve.yaml --check
```

3. Start the server. Replace `192.0.2.10` with the address of your computer on the network of the clients:

```
docker run -d --name modbus-serve --init --restart on-failure \
  --read-only --tmpfs /tmp --cap-drop ALL --security-opt no-new-privileges \
  -p 192.0.2.10:1502:1502 -v "$PWD/conf:/etc/modbus:ro" modbus-serve
```

The server listens on port 1502 of the container, because its user has no privilege. For clients that need port 502,
use `-p 192.0.2.10:502:1502`.

`--init` is necessary when the configuration has `exec` or `on-write` programs. Without it, a program that is stopped
at its time limit can leave dead processes in the container, and their number grows.

To load the file again after a change, run `docker kill -s HUP modbus-serve`. `docker stop` ends the server with exit
code 143.

### Change the options

The image accepts clients from the private IPv4 networks `10.0.0.0/8`, `172.16.0.0/12` and `192.168.0.0/16`. It
refuses every write, and it has no metrics.

Options after the name of the image replace **all** the default options. Give the file, `--listen` and
`--allow-from` again:

```
docker run -d --name modbus-serve --init --restart on-failure \
  --read-only --tmpfs /tmp --cap-drop ALL --security-opt no-new-privileges \
  -p 192.0.2.10:1502:1502 -v "$PWD/conf:/etc/modbus:ro" modbus-serve \
  serve /etc/modbus/serve.yaml --listen 0.0.0.0:1502 --allow-from 192.0.2.0/24
```

### Know which address the server sees

`--allow-from` and `--allow-write` compare the address that reaches the container. Docker can replace the address of
the client:

| Docker | Client | Address that the server sees |
|---|---|---|
| Docker Engine on Linux, IPv4 | another computer | the address of the client |
| Docker Engine on Linux, IPv4 | the computer itself, through `127.0.0.1` | the gateway of the Docker network, such as `172.17.0.1` |
| Docker Desktop on macOS | every client | one address of Docker, such as `192.168.65.1` |

When the server refuses a client, `docker logs modbus-serve` shows the address that it saw.

**Warning:** with Docker Desktop, an entry for the address of Docker accepts every client that can reach the port. The
default networks contain this address. Then:

- Publish the port on one address of a network that you trust, as in the example.
- Do not give an address of Docker, or a network that contains it, to `--allow-write`: every client could write. Use
  certificates and `--allow-write-role`, or run the server without a container.

### Use certificates

Global options come before `serve`:

```
modbus-serve --tls-files /etc/modbus/server-tls.yaml \
  serve /etc/modbus/serve.yaml --listen 0.0.0.0:1502 --allow-from 192.0.2.0/24
```

User 10001 must be able to read the TLS files. A key usually has mode 0600: on Linux, give the files to that user with
`sudo chown 10001:10001`. If the server cannot read a file, it stops with "permission denied".

### Add programs

The programs of `exec` and `on-write` run inside the container. The image has a shell and the basic tools of Ubuntu
only. For other tools, build your own image from this one:

```dockerfile
FROM modbus-serve
USER root
RUN apt-get update && apt-get install -y --no-install-recommends jq && rm -rf /var/lib/apt/lists/*
USER 10001:10001
```
