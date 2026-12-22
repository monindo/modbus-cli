# Give an AI agent access over MCP

`modbus mcp` is a Model Context Protocol server. Its tools only read, unless you allow writes.

## Read access

1. Add it to your agent. For Claude Code:

```sh
claude mcp add modbus -- modbus --site plant mcp
```

2. Ask your question, for example "Which units answer, and what are they?".

The target is the one of the command: a tool cannot choose another.

## Let the agent write some points

A write changes equipment. Decide with the operator which points an agent may change.

1. List them in the site profile, with limits:

```yaml
target: {tcp: 192.0.2.10}
points:
  - {name: room-setpoint, address: "hr:100", type: int16, scale: 0.1}
mcp:
  writable:
    - {point: room-setpoint, min: 18, max: 23}
```

2. Add the server with the write tool, and confirmation of each write:

```sh
claude mcp add modbus -- modbus --site plant mcp --allow-write --validate-each-write
```

`--validate-each-write` asks you in the application of the agent before each write. An application that cannot ask
cannot write. Without the option, the list of the profile is the only check.

See [the tools](../reference/mcp.md).
