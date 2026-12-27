# modbus-cli

[![Maven](https://img.shields.io/maven-metadata/v?metadataUrl=https%3A%2F%2Fmaven.monindo.com%2Fcom%2Fmonindo%2Fprotocol%2Fmodbus-cli%2Fmaven-metadata.xml&label=maven.monindo.com)](https://maven.monindo.com/com/monindo/protocol/modbus-cli/maven-metadata.xml)
[![Licence](https://img.shields.io/github/license/monindo/modbus-cli)](LICENSE)
[![Java 21](https://img.shields.io/badge/Java-21%2B-orange)](https://openjdk.org/projects/jdk/21/)
[![SBOM](https://img.shields.io/badge/SBOM-CycloneDX-blue)](#sbom-and-signatures)

`modbus` is one command for the people who install, commission, maintain and integrate Modbus devices, and for the AI
agents that help them. It speaks Modbus TCP, Modbus/TCP Security, and RTU and ASCII on serial lines or through
converters. It is built on the [modbus-java-client](https://github.com/monindo/modbus-java-client) and
[modbus-java-server](https://github.com/monindo/modbus-java-server) libraries. It is part of the
[Monindo protocol libraries](#monindo-protocol-libraries).

`com.monindo.protocol:modbus-cli` · Java 21 or later · AGPL-3.0-only

**Status: in development.** Version 0.x: the commands, their options and their outputs can change before 1.0.

## Help us: check it with your devices

We test `modbus` against third-party software in a lab. We now need results from real devices. If you have a device on a
test bench, run:

```bash
modbus --read-only --tcp 192.0.2.10 -u 1 probe
```

The command writes no value and no configuration, and leaves nothing in the device. Add `--range hr:0-99` to check your own
registers. It writes a report on your computer and sends it to nobody. The report holds the address, the names and the values
of the device.

Send the report to **dev@monindo.com**, also when every check passes. If you can, compare ten values with a tool that you
trust, and tell us the result. [How to check the command with your device](docs/how-to/check-the-command-with-your-device.md)
gives the steps, also for the write checks.

## What it does

- **Read** coils, discrete inputs and registers, as numbers or text, with types, word order and scale.
- **Point maps:** give names and units to addresses with a CSV file, and use the names in the commands.
- **Find:** check a connection, scan unit ids and readable addresses, read the identification of a device.
- **Change** values safely: a dry run, a confirmation, an audit trail, and a read-only lock.
- **Follow** values: one line for each change.
- **Keep and check:** snapshots, restore and undo, a survey of a site, a commissioning checkout with a report, and checks of a
  device on a test bench (`probe`, `probe-write`).
- **Simulate** devices: a built-in boiler room, your own file, or your point map.
- **Publish** the values of your scripts, files and HTTP addresses as a Modbus server
  ([how](docs/how-to/publish-values-from-scripts.md)).
- **Automate:** JSON output with a schema, exit codes, agent skills and an MCP server.
- **Connect:** a gateway to serial lines, and test certificates for Modbus/TCP Security.
- **Work in a browser:** the functions of the command in a page of your own computer
  ([how](docs/how-to/explore-devices-in-a-browser.md)), also
  [from the menu of your system](docs/how-to/open-the-page-from-the-menu.md).

## Get it

### macOS with Homebrew

For a Mac with Apple Silicon. The package has its own Java runtime, so you do not need to install Java. Homebrew needs
the Apple Command Line Tools (`xcode-select --install`).

Install:

```bash
brew install monindo/tap/modbus
modbus version
```

Upgrade from a previous version:

```bash
brew update
brew upgrade modbus
modbus version
```

The upgrade does not change your site profiles. If you gave the agent skills to an AI agent, run `modbus skills update`
after the upgrade, in each project that has them. If `modbus` was a shell alias for the jar, remove the alias:
otherwise your shell still runs the jar.

### Windows

There is no Windows package yet. Use the jar, with a Java runtime from `winget`. You need Windows 10 or 11.

1. In PowerShell, install Java 21:

```powershell
winget install --id EclipseAdoptium.Temurin.21.JRE --exact
```

2. Close PowerShell and open it again, so that it finds Java.
3. Download the latest version, and make the command `modbus`:

```powershell
$dir = "$env:LOCALAPPDATA\Programs\modbus"
$url = "https://maven.monindo.com/com/monindo/protocol/modbus-cli"
$version = ([xml](curl.exe -fsSL "$url/maven-metadata.xml")).metadata.versioning.release
New-Item -ItemType Directory -Force $dir | Out-Null
curl.exe -fsSLo "$dir\modbus.jar" "$url/$version/modbus-cli-$version-all.jar"
Set-Content "$dir\modbus.cmd" '@java -jar "%~dp0modbus.jar" %*'
```

4. Add the folder to your `PATH`, one time only:

```powershell
$path = [Environment]::GetEnvironmentVariable('Path', 'User')
[Environment]::SetEnvironmentVariable('Path', "$path;$dir", 'User')
```

5. Open a new terminal. The command works in PowerShell and in the Command Prompt:

```powershell
modbus version
```

To upgrade, do step 3 again. Your site profiles do not change.

Windows Firewall can ask about Java when you start `modbus sim`, `modbus serve` or `modbus gateway run`. Allow it on the private
network only if other computers must connect.

### Other systems, or the jar

You need Java 21 or later. Download the self-contained jar from the Maven repository of Monindo,
`https://maven.monindo.com`, or run it with [JBang](https://www.jbang.dev/):

```bash
# the latest released version; or set VERSION to the one that you want
VERSION=$(curl -fsSL https://maven.monindo.com/com/monindo/protocol/modbus-cli/maven-metadata.xml \
    | sed -n 's:.*<release>\(.*\)</release>.*:\1:p')
curl -fsSLo modbus.jar \
    https://maven.monindo.com/com/monindo/protocol/modbus-cli/$VERSION/modbus-cli-$VERSION-all.jar
java -jar modbus.jar version

jbang --repos mavencentral,monindo=https://maven.monindo.com com.monindo.protocol:modbus-cli:$VERSION version
```

To build it from the sources, see [CONTRIBUTING.md](CONTRIBUTING.md). Then run
`java -jar target/modbus-cli-*-all.jar`.

## Quick start

In these examples, `modbus` is the command that you installed, or `java -jar modbus.jar`; for the jar, make it a shell alias.
Start the simulator in one terminal:

```bash
modbus sim
```

In a second terminal:

```bash
modbus --tcp 127.0.0.1:1502 -u 1 identify
modbus --tcp 127.0.0.1:1502 -u 1 read ir:0 --type int16 --scale 0.1
modbus --tcp 127.0.0.1:1502 -u 1 dump ir --count 3
modbus --tcp 127.0.0.1:1502 -u 1 watch ir:0 ir:1 --duration 10s
```

The simulator refuses writes. To try a write, start it with `modbus sim --allow-write 127.0.0.1`, then:

```bash
modbus --tcp 127.0.0.1:1502 -u 1 write hr:0 550 --dry-run
modbus --tcp 127.0.0.1:1502 -u 1 write hr:0 550
```

[Read your first value](docs/tutorials/read-your-first-value.md) does the same steps with explanations.

Before a change, `modbus` shows the items as they are and asks you to confirm. `--dry-run` sends nothing. `--read-only`
refuses every change. Each change goes into an audit trail.

Data goes to standard output; diagnostics go to standard error. On a terminal the output is a table; in a pipe it
is JSON. The exit codes are stable: see the [command reference](docs/reference/commands.md#exit-codes).

## Documentation

| You want to | Read |
|---|---|
| Try the command on one computer, in five minutes | [Read your first value](docs/tutorials/read-your-first-value.md) |
| Publish the values of scripts and files over Modbus | [Publish values from scripts and files](docs/how-to/publish-values-from-scripts.md) |
| Work on a real site | [Use a site profile](docs/how-to/use-a-site-profile.md) |
| Give names and units to addresses | [Make a point map](docs/how-to/make-a-point-map.md) |
| Find why a device does not answer | [Find why a device does not answer](docs/how-to/troubleshoot.md) |
| Give the tools to an AI agent, read-only or with a list of points to write | [Connect an AI agent with MCP](docs/how-to/connect-an-ai-agent-with-mcp.md) |
| Explore the devices in a web browser | [Explore devices in a browser](docs/how-to/explore-devices-in-a-browser.md) |
| Understand the safety rules | [Safety rules](docs/explanation/safety.md) |
| See every command and option | [Command reference](docs/reference/commands.md) |
| See every page | [Documentation](docs/README.md) |
| See what changed in each version | [Changelog](CHANGELOG.md) |

## Build

`modbus` uses the Monindo Modbus libraries. Clone the repositories side by side, then build them in this order:

```bash
(cd ../modbus-java-common && mvn -B install)
(cd ../modbus-java-client && mvn -B install)
(cd ../modbus-java-server && mvn -B install)
(cd ../modbus-java-serial && mvn -B install)
mvn -B package
```

The self-contained jar is `target/modbus-cli-VERSION-all.jar`. See [CONTRIBUTING.md](CONTRIBUTING.md).

## Security

Plain Modbus has no authentication and no encryption. Use Modbus/TCP Security, or a network that you trust. Use the CLI
only on a network that you are allowed to use, and test changes on a test network first. The project does not claim
IEC 62443 compliance or certification.

To report a vulnerability, read [SECURITY.md](SECURITY.md). To report a bug or ask for a feature, read
[CONTRIBUTING.md](CONTRIBUTING.md).

## SBOM and signatures

Each release in the Maven repository has an SBOM, in the CycloneDX format. It lists the libraries that the CLI runs
with, with their versions and licences.

Monindo signs each file of a release with its release key. The signature of a file is the file with `.asc` added to
its name, in the same folder. The release key:

- User ID: `Monindo <dev@monindo.com>`
- Fingerprint: `9B89 50E0 AE27 1249 B236  D753 7F60 8781 D422 5E28`

To verify the jar that you downloaded in [Get it](#get-it), download its signature and the SBOM, get the key from a
key server, then verify the signature:

```bash
curl -fsSLo modbus.jar.asc \
    https://maven.monindo.com/com/monindo/protocol/modbus-cli/$VERSION/modbus-cli-$VERSION-all.jar.asc
curl -fsSLO https://maven.monindo.com/com/monindo/protocol/modbus-cli/$VERSION/modbus-cli-$VERSION-cyclonedx.json
gpg --keyserver hkps://keys.openpgp.org --recv-keys 9B8950E0AE271249B236D7537F608781D4225E28
gpg --verify modbus.jar.asc modbus.jar
```

gpg must print `Good signature from "Monindo <dev@monindo.com>"`. If it warns that the key is not certified, make
sure that the fingerprint that it prints is the fingerprint above.

## Monindo protocol libraries

Monindo publishes open-source Java libraries and command-line tools for building and industrial automation protocols.
They share one design: Java 21 or later, no third-party runtime dependency in the core libraries, network writes
refused by a server until the application allows them, and tests against independent third-party implementations.

| Protocol | Shared layer | Client | Server | Command line | Other |
|---|---|---|---|---|---|
| BACnet | [bacnet-java-common](https://github.com/monindo/bacnet-java-common) | [bacnet-java-client](https://github.com/monindo/bacnet-java-client) | [bacnet-java-server](https://github.com/monindo/bacnet-java-server) | [bacnet-cli](https://github.com/monindo/bacnet-cli) (`bacnet`) | |
| EtherNet/IP and CIP | [ethip-java-common](https://github.com/monindo/ethip-java-common) | [ethip-java-client](https://github.com/monindo/ethip-java-client) | [ethip-java-server](https://github.com/monindo/ethip-java-server) | [ethip-cli](https://github.com/monindo/ethip-cli) (`ethip`) | |
| Modbus | [modbus-java-common](https://github.com/monindo/modbus-java-common) | [modbus-java-client](https://github.com/monindo/modbus-java-client) | [modbus-java-server](https://github.com/monindo/modbus-java-server) | [modbus-cli](https://github.com/monindo/modbus-cli) (`modbus`) | [modbus-java-serial](https://github.com/monindo/modbus-java-serial) (serial ports) |
| S7comm | [s7comm-java-common](https://github.com/monindo/s7comm-java-common) | [s7comm-java-client](https://github.com/monindo/s7comm-java-client) | [s7comm-java-server](https://github.com/monindo/s7comm-java-server) | [s7comm-cli](https://github.com/monindo/s7comm-cli) (`s7`) | |

## Licence

The code is under AGPL-3.0-only. The agent skills are under MIT-0. See [LICENSE](LICENSE) and [NOTICE](NOTICE).

MODBUS is a registered trademark of Schneider Electric USA, Inc., used under licence by the Modbus Organization, Inc.
This project is not affiliated with or endorsed by them.
