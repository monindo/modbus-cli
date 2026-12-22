# Survey a site

These commands only read. A scan sends many requests: ask the operator of a plant first.

1. Find the units and their identification: `modbus --tcp 192.0.2.10 survey --report site.html`.
2. To add the readable addresses: `modbus --tcp 192.0.2.10 survey --units 1-10 --addresses --to 999`.
3. Check lost and slow answers: `modbus --tcp 192.0.2.10 audit health --units 1-10 --count 50`.
4. Keep the values: see [snapshots](snapshot-and-undo.md).
