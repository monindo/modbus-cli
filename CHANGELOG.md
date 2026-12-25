# Changelog

The versions of the `modbus` command. It has the same version as the Modbus libraries that it uses.

The changes for a user of the command in each released version, the most recent first, with the changes of the output
schemas and exit codes. Each version also has a release page on GitHub, with how to get the files and how to verify
them.

A version number has three parts, as the libraries. Before 1.0, a new minor or patch version can change the command
line; the list says so when it does. The JSON schema of an output gets a new number when a field changes its meaning
or goes away.

## 0.2.0 - 2026-12-25

- Security: `serve --metrics` on an address that is not loopback now needs `--metrics-allow-from`. Without it, the command
  stops with a usage error. Add the option to your scripts.
- Security: the metrics endpoint refuses a client that is not in the list, with the status 403. The list takes 32 entries
  at most.
- Security: the container image of `serve` now starts from Ubuntu 22.04, with a fixed digest. CVE-2026-150246 does not
  affect this base.
- Writes: `--register-writes both|single|multiple` selects function 06 or 16. The key `register-writes` of a site profile
  does the same. `gateway run` does not use it.
- Writes: with `single`, the tool refuses a write that needs several registers in one request. It sends nothing.
- Point maps: the type `uint64` and the column `bit` are new. A bit of a register is for reading only: use `mask-write` to
  change it.
- Correction: `undo` writes the values from before the session, with one write for each range. Before, it also sent the
  values in between.
- Correction: several clients that write at the same time no longer stop `gateway run`.
- TLS: the connection error and `doctor` tell why the handshake failed. Examples are an untrusted certificate, another
  name or an expired certificate.
- Snapshots: the option for the file is now `snapshot --file`. The earlier name `--to` still works.
- Agents: the descriptions of the MCP tools give the defaults and the limits. The skills cover every command.
- Container: the scripts `container/build.sh` and `container/smoke.sh` build and test the image. The guide gives options
  that protect the container.
- Documentation: the pages have a new structure and new addresses.

## 0.1.3 - 2026-12-22

- First release of the `modbus` command.
- Read and write coils and registers, with value types, word order and scale. `watch` follows values.
- Give names to addresses with CSV point maps, and keep targets and safety settings in site profiles.
- Find devices and check them: `doctor`, `ping`, `identify`, `scan`, `survey`, `audit health` and `probe`.
- Keep and restore values: `snapshot`, `diff`, `restore` and `undo`. `checkout` runs a commissioning plan and writes a
  report.
- Use line functions: diagnostics, file records, FIFO queues and functions of a device maker.
- Be a device: `sim` simulates one, and `serve` publishes values from programs, files, HTTP or standard input.
- Forward Modbus TCP clients to a serial line or another target with `gateway run`.
- Explore a target in a web browser with `ui`, and make test certificates with `tls cert`.
- Give an AI agent access with the MCP server and the agent skills.
- Get output as a table, JSON, CSV or Markdown, as the command allows, with documented schemas and exit codes.
- Security: before a change, the tool shows the current items and asks you to confirm. Each change goes into an audit
  trail.
- Security: `--dry-run` sends no change, and `--read-only` refuses every change.
- Security: `sim`, `serve` and `gateway run` listen on this computer by default, and refuse writes until you allow them.
- Security: the MCP server only reads, unless you use `--allow-write`. Then the site profile limits the points and
  values.
- Security: the web explorer of `ui` listens on this computer only and needs the key of its session. It asks for
  confirmation before each change.
- Security: in CSV output, a field that could be a spreadsheet formula gets a `'` in front, unless it is a number.
  This changes such a name or unit of measure in `map export` and `map import`.
