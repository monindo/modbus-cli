# Checkout plan

A YAML file. An unknown key is an error.

| Key | Meaning |
|---|---|
| `site` | the site profile that the plan is for; another site is refused |
| `defaults.settle` | time to wait for an expectation, 0s to 1h (10s) |
| `defaults.tolerance` | difference allowed for a number (0) |
| `points` | 1 to 1000 points |

| Key of a point | Meaning |
|---|---|
| `name` | name in the reports |
| `command` | `{point, value, type, order, scale}`: write, then check |
| `read` | `{point, type, order, scale}`: check only |
| `expect` | `{point, value, tolerance}` or `{point, min, max}`; required for `read`. Without it, a command expects its value |
| `settle` | wait of this point |

`point` is a name of the point map, or an address such as `hr:100`.

Each point ends with `pass`, `fail`, `error` or `not-run`. Exit code 0: each point passed and each value was written
back. Else 6. A command whose value before cannot be read refuses the whole plan.
