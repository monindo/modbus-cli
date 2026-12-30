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

`write`, `mask-write`, `restore`, `undo`, `checkout`, `probe-write`, `file put`, `diag control` and `raw` pass the same checks.
`raw` sends a function of the device maker: `modbus` cannot know what it changes, and cannot undo it.

## Checks that write

`probe` changes no value. `probe-write` does: it writes another value to each point or range that you name, several
times. Use it on a test bench only. It passes the checks above, and it has more rules:

- Without `--point` and `--range`, it sends nothing.
- It leaves out a value that moves by itself, because something else controls it.
- It puts the value from before back after each check, also after a failure and on Ctrl+C. If the device does not answer,
  it tries for some seconds.
- After a write without an answer, it looks again some seconds later: a slow device can do the write after the time limit.
- It refuses a range that holds registers of a point of several registers.
- It writes only over a value that it knows. If another program changed the value, `probe-write` leaves it and tells you.
- It refuses unit 0, which can be a broadcast.
- An agent cannot run it through `modbus mcp`.

A lost network can leave a changed value. The end of the run and the report name it. If the process is killed, nothing
names it: `modbus audit log` shows the writes. `modbus undo` can put the value back later. It cannot do that when the device
rounded or limited the value: write the value from before yourself.

## Agents and the page in a browser

An agent changes nothing, unless `modbus mcp --allow-write` serves it. Then the `mcp.writable` list of the site
profile limits it.

The page of `modbus ui` listens on this computer only and needs the key of its session. It can connect to each address
that you type, as the command can, and to none before you choose: a computer that you take from one customer to the next
sends nothing to the wrong site. A change of the site waits for the tasks of the open device, and a tab that shows the
old site cannot send to the new one. Each change names the site. A read-only lock stays: the page cannot remove it. The
page shows each change with the
values before and after, and sends it only after your answer. Then it reads the device again: if the plan is not the
same, it sends nothing. A change with a large effect also needs the name of the site. The page runs only the `serve`
configurations that `--serve-config` names, and it never shows a private key. Every program that runs with your rights
on this computer can read what you can read, also the key of the session on the terminal.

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
