#!/bin/sh
# Builds the container image of the modbus command from the self-contained jar of this checkout, for the platform of
# this computer. Run `mvn -B package` first. Usage: container/build.sh [TAG]   (default tag: modbus-serve)
set -eu
root=$(cd "$(dirname "$0")/.." && pwd)
tag=${1:-modbus-serve}
# The first <version> of pom.xml is the version of the project: target/ can also hold jars of other versions.
version=$(sed -n 's/^ *<version>\([^<]*\)<\/version>.*/\1/p' "$root/pom.xml" | head -n 1)
jar="$root/target/modbus-cli-$version-all.jar"
if [ -z "$version" ] || [ ! -f "$jar" ]; then
    echo "no $jar: run mvn -B package first" >&2
    exit 2
fi
context=$(mktemp -d)
trap 'rm -rf "$context"' EXIT
trap 'exit 130' INT
trap 'exit 143' TERM
cp "$root/container/Dockerfile" "$context/Dockerfile"
cp "$jar" "$context/modbus.jar"
docker build --build-arg "VERSION=$version" -t "$tag" "$context"
echo "built $tag from $(basename "$jar")"
