# modbus-cli: no API documentation

`com.monindo.protocol:modbus-cli` is the `modbus` command. Its module exports no Java package, so it has no API
documentation. Each release has a javadoc jar: this file is its content.

Run the command with `java -jar modbus-cli-<version>-all.jar`. Run `modbus describe` to get every command, its options
and its output formats in JSON. The command reference is in the `docs/` folder of the source repository.

For a Java API, use the libraries `com.monindo.protocol:modbus-client` and `com.monindo.protocol:modbus-server`.
