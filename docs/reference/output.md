# Output reference

## Formats

`--output` chooses `table`, `json`, `jsonl`, `csv` or `md`, as the command allows. Without it, a terminal gets a
table and a pipe gets JSON. Data goes to standard output. Notes, warnings and errors go to standard error.

## CSV

A spreadsheet can run a text as a formula. In CSV output, a field that starts with `=`, `+`, `-`, `@`, a tab or a
carriage return gets a `'` in front. A number does not change. This applies to `map export` and `map import` too: a
name or a unit of measure of that kind changes. Such a name or unit must have at most 63 characters.

## JSON

Each document has a `schema` field, such as `modbus-cli/read/1`. A change of the meaning or the removal of a field
gives a new number. `modbus describe` gives the schema of each command.

In `read` and `watch`, `raw` holds the registers as numbers, or the bits as 0 and 1.

## Exit codes

| Code | Meaning |
|---|---|
| 0 | success |
| 1 | internal error |
| 2 | usage error |
| 3 | no answer |
| 4 | the device answered with an exception response, or with a frame that is not valid |
| 5 | refused by a safety rule |
| 6 | partial result |
| 130 | stopped by Ctrl+C |
| 143 | stopped by a termination request |

## Audit trail

`audit.jsonl` in the state directory, one line for each change, schema `modbus-cli/audit/1`: the time, the session,
who asked, the command, the site, the target, the unit, the address, the items before, the items sent and the result.
