# Point map columns

The first line names the columns. `name` and `address` are needed; the others are optional. A file with another
column gives no point.

| Column | Meaning | Default |
|---|---|---|
| `name` | name of the point, unique | |
| `unit` | unit id, 0 to 255 | the unit of the site |
| `address` | `hr:100`, `ir:0`, `coil:5`, `di:2`, or a number such as `40101` | |
| `type` | `bool`, `int16`, `uint16`, `int32`, `uint32`, `int64`, `uint64`, `float32`, `float64`, `string` | `bool` or `uint16` |
| `length` | registers of a `string` | |
| `order` | `abcd`, `cdab`, `badc`, `dcba` | `abcd` |
| `scale` | value = raw * scale + offset | 1 |
| `offset` | | 0 |
| `measure` | unit of measure, such as `degC` | |
| `bit` | one bit of a register, 0 (lowest) to 15, after `order`; the type is `bool` | the whole register |

```
name,unit,address,type,length,order,scale,offset,measure
supply-temp,1,ir:0,int16,,,0.1,,degC
energy,1,ir:10,uint32,,cdab,0.1,,kWh
setpoint,1,hr:0,int16,,,0.1,,degC
```

A name and a unit of measure have at most 64 characters. In CSV that `modbus` writes, a field that starts with `=`,
`+`, `-`, `@`, a tab or a carriage return and is not a number gets a `'` in front. This also changes such a name on
import.
