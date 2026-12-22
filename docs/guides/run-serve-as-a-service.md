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

## In a container

1. Copy the self-contained jar to `container/modbus.jar`.
2. Run `docker build -t modbus-serve container/`.
3. Run `docker run -p 1502:1502 -v "$PWD/conf:/etc/modbus:ro" modbus-serve`.

The image starts `serve /etc/modbus/serve.yaml` on every address of the container. It accepts the private networks
and refuses every write. Change the command of the container for your network.

The scripts run inside the container. Add their programs to the image.
