# Documentation of modbus-cli

Start with [Read your first value](tutorials/read-your-first-value.md). Then use the how-to guides for a task, the
reference for exact names and defaults, and the explanation to understand the design.

## Tutorials

| Page | Content |
|---|---|
| [Read your first value](tutorials/read-your-first-value.md) | The simulator, a read, a point map and a write |

## How-to guides

| Page | Content |
|---|---|
| [Use a site profile](how-to/use-a-site-profile.md) | Keep the target, the safety settings and the points |
| [Make a point map](how-to/make-a-point-map.md) | Names and units for addresses |
| [Connect on a serial line](how-to/connect-on-a-serial-line.md) | RTU and ASCII, adapters and converters |
| [Use Modbus/TCP Security](how-to/use-modbus-tls.md) | Certificates on both sides |
| [Find why a device does not answer](how-to/troubleshoot.md) | The checks, in order |
| [Publish values from scripts and files](how-to/publish-values-from-scripts.md) | Be a Modbus server for your values |
| [Run serve as a service](how-to/run-serve-as-a-service.md) | Systemd and container |
| [Keep and restore the values of a device](how-to/snapshot-and-undo.md) | Snapshot, diff, restore, undo |
| [Survey a site](how-to/survey-a-site.md) | What answers behind a target |
| [Run a checkout plan](how-to/run-a-checkout-plan.md) | Command, check, write back |
| [Check the command with your device](how-to/check-the-command-with-your-device.md) | `probe`, `probe-write` and the report to send us |
| [Report a protocol anomaly](how-to/report-a-protocol-anomaly.md) | A line for an issue |
| [Connect an AI agent with MCP](how-to/connect-an-ai-agent-with-mcp.md) | The MCP server, with or without writes |
| [Forward clients to a target](how-to/run-a-gateway.md) | A gateway to a serial line |
| [Work with a device in a browser](how-to/explore-devices-in-a-browser.md) | The page of `modbus ui` |
| [Open the page from the menu](how-to/open-the-page-from-the-menu.md) | A menu entry on Windows, macOS and Linux |
| [Make certificates for a test](how-to/make-test-certificates.md) | An authority, a server, clients with roles |
| [Install agent skills](how-to/install-agent-skills.md) | Let an AI agent use `modbus` |

## Reference

| Page | Content |
|---|---|
| [Command reference](reference/commands.md) | Every command and option |
| [Configuration](reference/configuration.md) | Files, directories and environment variables |
| [Configuration of serve](reference/serve-configuration.md) | Points, sources, programs and writes |
| [Checkout plan](reference/checkout-plan.md) | The file of `checkout` |
| [MCP server](reference/mcp.md) | Tools and limits |
| [Output](reference/output.md) | Formats, schemas and exit codes |
| [Limits](reference/limits.md) | Limits and defaults |

## Explanation

| Page | Content |
|---|---|
| [Safety rules](explanation/safety.md) | What protects the equipment |

## Maintenance

`reference/commands.md` and `reference/limits.md` are the output of `modbus describe --output md --page
commands|limits`. Do not edit them. The other pages describe the current code: update a page when a command, a default
or a behaviour that it describes changes. `DocsConsistencyTest` checks that every page is in this index and that its
links resolve.
