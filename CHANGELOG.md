# Changelog

The versions of the `modbus` command. It has the same version as the Modbus libraries that it uses.

The changes for a user of the command in each released version, the most recent first, with the changes of the output
schemas and exit codes. Each version also has a release page on GitHub, with how to get the files and how to verify
them.

A version number has three parts, as the libraries. Before 1.0, a new minor or patch version can change the command
line; the list says so when it does. The JSON schema of an output gets a new number when a field changes its meaning
or goes away.

## 0.2.2 - 2026-12-30

- Security: one client can no longer block the metrics endpoint of `serve` with a part of a request.
- Security: the metrics endpoint serves 8 clients at the same time, with 10 s for each. When all places are taken, a new
  client replaces the one that waited longest.
- Security: a number with a huge exponent from a source of `serve` is now a failure of that source. Before, it used all the
  memory.
- Security: on `rtu-tcp`, `ascii-tcp` and serial targets, a peer that does not stop sending can no longer hold the tool.
- Security: in the page of `ui`, a tab that shows the old site cannot send to the new one. Each change names the site.
- Compatibility: a number in a `serve` file, a simulation file, a checkout plan or a site has at most 64 characters. Its
  exponent is from -400 to 400.
- Compatibility: the table of `site list` has a new column, `DESCRIPTION`. Version 0.2.1 refuses a profile with a
  description or unit names.
- Page: without a target or a default site, you choose a site first. At the first start, the page can also start a
  simulated device.
- Page: you can change the site while the page runs. It waits for the tasks of the open device, or stops them after your
  answer. A checkout writes its values back first.
- Page: **Checks** and **Compare** are now views of their own, and there are new colours.
- Page: the address in the browser holds your place. Bookmarks, reload, Back and Forward work.
- Page: it keeps the theme, the help panel, the interval of **Live** and the last 8 sites and devices, with your last place.
- Page: when a checkout, a write check or an undo cannot write a value back, each view shows it until you read it.
- Page: you can download several files of one task as one archive.
- Sites: `site add` and `site set` have `--description`. `site set --device` names a unit. `site use --none` removes the
  default site.
- Sites: `site list` shows the descriptions, and a profile that is not valid no longer stops it.
- Checks: the JSON output of `checkout` has a new field, `notRestoredItems`.
- Reports: the HTML reports have the new colours.

## 0.2.1 - 2026-12-27

- Security: `sim` and `serve` on a shared RTU line no longer read the response of another slave as a request. Before, they
  could take data of that response as a command.
- Security: the page of `ui` now also refuses reads that another site starts. It shows invisible and direction marks in
  device texts. It still has a strict content policy, and loads nothing from another server.
- Security: a report of `probe` now holds the address, the names and the values of the device. The tool sends it to nobody.
  Do not put it in a public issue.
- Page: `modbus ui` has a new page to read, watch, write, check, compare and simulate. It shows each change with the values
  before and after, and sends it after your answer.
- Page: `ui` starts without a target. The page connects to an address that you type, a saved site or one of the last 8
  devices.
- Page: `ui --open` opens the browser. `--idle` stops the tool when no page is open and no job runs. The page has a
  **Quit** button.
- Page: the page runs a `serve` configuration only if you name it with `ui --serve-config`.
- Checks: `probe` also checks the points of the map, the diagnostic functions and the identification. `--range`,
  `--file-record` and `--fifo` add checks. It changes no value.
- Checks: `probe-write` writes other values to the points that you name, then puts back the values from before. Use it on a
  test bench only. Agents cannot run it through `modbus mcp`.
- Compatibility: `probe` always writes a report file, with the schema `modbus-probe/2`. The option `--include-values` is
  gone. The exit code is 6 when a check fails or gets no answer.
- Compatibility: `dump` has the schema `modbus-cli/dump/2`, and `map check` has `modbus-cli/map-check/2`. Each error of
  `map check` now has a line and a message.
- Compatibility: `--retries` accepts 0 to 5. Before, the limit was 10. A site profile with a larger number is refused:
  correct its file.
- Registers: `dump --interpret` shows the registers as integers, floating point numbers and text, in each word order.
- Sites: `site set` changes the unit, the timeout, the retries and the register writes of a profile. The rest of the file
  stays.
- Correction: `undo` looks at the value in the device to decide if a write without an answer was done. It also takes writes
  that lost the connection.
- Correction: `undo` leaves a value that another program wrote again.
- Correction: the simulator and the other servers of the tool have the corrections of
  [modbus-server 0.2.1](https://github.com/monindo/modbus-java-server/releases/tag/v0.2.1).
- Reports: the HTML reports show the version of the tool and the date.
- Agents: the skills tell an agent never to run `probe-write`. The MCP tool `probe` writes its report in the directory of
  the server.
- Documentation: the README tells how to install the tool on Windows with the jar. A new guide adds the page to the menu of
  Windows, macOS and Linux.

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
