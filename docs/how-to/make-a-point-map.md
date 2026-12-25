# Make a point map

A point map is a CSV file that gives a name, a type, a scale and a unit of measure to Modbus addresses. Take them
from the register table of the device.

1. Find how the device document counts. `40001` often means holding register 0, but not always.
2. Write one line for each point. Only `name` and `address` are needed:

   ```
   name,unit,address,type,length,order,scale,offset,measure
   energy,1,ir:10,uint32,,cdab,0.1,,kWh
   label,1,hr:10,string,8,,,,
   ```

   For one bit of a status register, add the column `bit` with a number from 0 (the lowest bit) to 15:

   ```
   name,address,bit
   pump-fault,hr:20,3
   ```

3. Check the file. Correct each error and read each warning:

   ```
   modbus map check points.csv
   ```

4. Compare some values with the display of the device:

   ```
   modbus --tcp 192.0.2.10 -u 1 --read-only read ir:10 --type uint32 --order cdab
   ```

   When a number is very large or nonsense, try another `--order`.

5. Import the file into the site:

   ```
   modbus --site plant map import points.csv
   ```

`modbus map diff old.csv new.csv` shows what changed between two versions.
