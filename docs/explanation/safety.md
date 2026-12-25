# Safety rules

A Modbus write can start a pump or open a valve. Modbus itself asks no question and, over TCP and serial lines, knows
no user. `modbus` adds these protections.

## Before a change

1. **The read-only lock.** `--read-only`, `MODBUS_READ_ONLY=1`, or `read-only: true` in the site profile refuse every
   change.
2. **The plan.** The items are read first, so that you see them.
3. **The dry run.** `--dry-run` shows the change and sends nothing.
4. **The confirmation.** `modbus` asks on the terminal. Without a terminal, the change needs `--yes`.
5. **The audit trail.** Each change is written to a file, with the items before and the result. When the file cannot
   be written, nothing is sent.

A write is sent once. After a timeout, you do not know if the device got it: read the value.

## Commands that change

`write`, `mask-write`, `restore`, `undo`, `checkout`, `file put`, `diag control` and `raw` pass the same checks.
`raw` sends a function of the device maker: `modbus` cannot know what it changes, and cannot undo it.

## Agents and the web explorer

An agent changes nothing, unless `modbus mcp --allow-write` serves it. Then the `mcp.writable` list of the site
profile limits it. The web explorer listens on this computer only, and asks before each change.

## The gateway

`modbus gateway run` refuses every write, unless `--allow-write` or `--allow-write-role` names who may write. It does
not ask for confirmation. A read-only lock refuses to start it with writes.

## Servers

`modbus sim` and `modbus serve` listen on this computer only, unless you give another address and who may connect.
They refuse every write without `--allow-write` or `--allow-write-role`, and then accept it only for writable points.

## Programs that serve runs

`serve` runs the programs of its configuration with your rights. A person who can change that file can run any
program, so protect it as you protect a script.

A master never chooses a program or an argument. A written value reaches an `on-write` program in the environment and
on standard input. Quote it in a shell script, and do not give it to `eval`. A program that fails refuses the write,
so the master knows.

## Agents

An agent that writes through `modbus` can only write the points that the site profile lists, to the target of that
profile, inside the limits of each entry. It cannot use `mask-write` or give another target.

## What this does not protect

The network. Anyone who can reach a Modbus TCP device can write to it without `modbus`. Use Modbus/TCP Security, a
separate network and a firewall.

A scan sends many requests. Some old devices and lines do not like them. Ask before you scan a plant in operation.
