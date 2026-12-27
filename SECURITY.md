# Security policy

## Report a vulnerability

Send an e-mail to [dev@monindo.com](mailto:dev@monindo.com). Do not open a public issue for a vulnerability
that has no fix yet.

Include in your report:

1. The repository and the version (`modbus version`).
2. What an attacker can do, and what access the attacker needs.
3. The steps, a packet capture or a test that shows the problem.
4. The name to credit, if you want one.

Do not test on equipment or an installation that you do not own. Remove addresses, keys and process data of your
site from captures.

One report is enough for modbus-cli and the Modbus libraries: the same team maintains them.

## What happens next

The maintainers reproduce the problem and find the affected versions. They publish a new version with the fix, and
describe the vulnerability in its release notes. Please keep the details private until then.

## Supported versions

The latest release receives security fixes.

## What is a vulnerability

Examples:

- A message from a device, or a file that the command reads, stops it, or uses memory, threads or time without a
  limit.
- A change reaches a device without the confirmation, or in read-only mode.
- A server of the command (`sim`, `serve`, `gateway run` or `ui`) admits a client or accepts a write that it must
  refuse.
- The page of `ui` listens on an address that is not loopback, or answers a request for data or a change
  without the key of the session.
- Text of a device runs as code in the page of `ui`, or the page loads something from another server.
- Text from a device or a file controls the terminal, or runs in the shell.
- A change is not in the audit trail.
- A private key or a password appears in an output, a log or the audit trail.

Plain Modbus TCP and Modbus on a serial line have no authentication and no encryption. A CRC or an LRC finds
transmission errors. It does not stop an attacker. That a host on the network or a device on the line can read the
traffic or send a request is a limit of the protocol, not a vulnerability of this program. Use Modbus/TCP Security, a
segmented network and a firewall, and protect the serial lines physically.

This program has no certification and claims no conformity to a security standard.
