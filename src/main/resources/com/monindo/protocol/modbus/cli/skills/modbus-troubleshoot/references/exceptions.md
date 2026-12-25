# Exception codes

| Code | Name | What to check |
|---|---|---|
| 1 | illegal function | The device does not have this function, or refuses writes from this client. For a write of registers, it can have only function 06 or only function 16: read its manual, then use `--register-writes`. Another write needs a new approval. |
| 2 | illegal data address | The address or the count goes past what exists. Try `scan addresses`. |
| 3 | illegal data value | The value or the count is not accepted. Check the range of the device document. |
| 4 | server device failure | The device failed to carry out the request. Check the device. |
| 5 | acknowledge | The device accepted a long operation. Read the result later. |
| 6 | server device busy | Retry later. Poll less often. |
| 8 | memory parity error | A fault of the file memory of the device. |
| 10 | gateway path unavailable | The gateway has no route to the unit. Check its configuration. |
| 11 | gateway target device failed to respond | The unit behind the gateway does not answer. Check the unit id and the line. |
