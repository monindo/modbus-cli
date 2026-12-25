# Addresses, types and word order

## Tables

| Name | Table | Access |
|---|---|---|
| `coil` | coils, 1 bit | read, write |
| `di` | discrete inputs, 1 bit | read |
| `ir` | input registers, 16 bits | read |
| `hr` | holding registers, 16 bits | read, write |

## Two ways to write an address

`hr:100` is the zero-based address that the request carries. A number of 5 or 6 digits, such as `40101`, is the
data-model number: the first digit gives the table (0 coil, 1 discrete input, 3 input register, 4 holding register)
and the rest is the address plus one. So `40101` is `hr:100`.

Device documents do not all follow this. When a value looks wrong or the device answers with exception 2, try the
address one lower or one higher, and ask the human which convention the document uses.

## Types

`bool`, `int16`, `uint16`, `int32`, `uint32`, `int64`, `uint64`, `float32`, `float64`, `string`. A type of more than 16 bits
takes several registers.

## Word order

The order of the bytes of a 32-bit value `ABCD` in two registers: `abcd` (the default), `cdab`, `badc`, `dcba`. A
value that is very large, very small or nonsense often has the wrong word order.
