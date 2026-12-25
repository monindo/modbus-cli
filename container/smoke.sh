#!/bin/sh
# Tests an image of the modbus command. Usage: container/smoke.sh IMAGE [X.Y.Z]
# Needs docker only. It publishes no port and removes what it creates. DOCKER_DEFAULT_PLATFORM selects the platform.
# Exit status: 0 the image is good, 1 a check failed, 2 usage error.
set -u

if [ $# -lt 1 ] || [ $# -gt 2 ] || [ -z "$1" ]; then
    echo "usage: container/smoke.sh IMAGE [X.Y.Z]" >&2
    exit 2
fi
image=$1
version=${2:-}
here=$(cd "$(dirname "$0")" && pwd) || exit 1
work=$(mktemp -d) || exit 1
id=modbus-smoke-$$-$(basename "$work" | tr -cd 'A-Za-z0-9')
server=$id-server
network=$id-net

cleanup() {
    docker ps -aq --filter "label=modbus-smoke=$id" | while read -r c; do
        docker rm -f -v "$c" > /dev/null 2>&1
    done
    docker network rm "$network" > /dev/null 2>&1
    rm -rf "$work"
}
trap cleanup EXIT
trap 'exit 129' HUP
trap 'exit 130' INT
trap 'exit 143' TERM

fail() {
    echo "FAILED: $*" >&2
    if docker inspect "$server" > /dev/null 2>&1; then
        echo "--- log of the server" >&2
        docker logs "$server" >&2 2>&1
    fi
    exit 1
}

ok() {
    echo "ok: $*"
}

# contained COMMAND(run|create) ARGUMENT...: docker with the hardening options of the guide.
contained() {
    verb=$1
    shift
    docker "$verb" --label "modbus-smoke=$id" --read-only --tmpfs /tmp --cap-drop ALL \
        --security-opt no-new-privileges "$@"
}

# client ARGUMENT...: the command in a second container, on the network of the server. The state directory is
# writable: without an audit trail the command refuses a write itself, and the server is not tested.
client() {
    contained run --rm --network "$network" -e MODBUS_STATE_DIR=/tmp/state "$image" \
        --tcp "$server:1502" -u 1 --timeout 20s "$@"
}

# reads VALUE: whether the client reads this value from the server.
reads() {
    client read hr:0 -o json > "$work/read" 2>&1 && grep -Eq "\"value\" *: *$1([^0-9.]|\$)" "$work/read"
}

# wait_for VALUE: reads until the value is there. The limit is long enough for an emulated platform.
wait_for() {
    end=$(($(date +%s) + 120))
    until reads "$1"; do
        [ "$(docker inspect -f '{{.State.Running}}' "$server")" = true ] || fail "the server stopped"
        [ "$(date +%s)" -lt "$end" ] || fail "no value $1 from the server in 120 s: $(cat "$work/read")"
        sleep 1
    done
}

mkdir "$work/conf" && cp "$here/smoke/serve.yaml" "$work/conf/serve.yaml" || exit 1
# User 10001 of the container reads the directory.
chmod 755 "$work" "$work/conf" && chmod 644 "$work/conf/serve.yaml" || exit 1

# 1. Version and usage error
contained run --rm "$image" version -o json > "$work/version" 2>&1 || fail "version: $(cat "$work/version")"
if [ -n "$version" ]; then
    got=$(sed -n 's/^ *"cli" *: *"\([^"]*\)".*/\1/p' "$work/version")
    [ "$got" = "$version" ] || fail "version gives '$got', not '$version'"
fi
contained run --rm "$image" --no-such-option > "$work/usage" 2>&1
code=$?
[ $code -eq 2 ] || fail "a usage error gives exit status $code, not 2: $(cat "$work/usage")"
ok "version and usage error"

# 2. User and labels
contained create --name "$id-inspect" "$image" version > /dev/null || fail "cannot create a container"
user=$(docker inspect -f '{{.Config.User}}' "$id-inspect")
[ "$user" = 10001:10001 ] || fail "the user is '$user', not 10001:10001"
uid=$(contained run --rm --entrypoint id "$image" -u) || fail "cannot run id"
[ "$uid" = 10001 ] || fail "the process runs as '$uid', not 10001"
label() {
    docker inspect -f "{{index .Config.Labels \"org.opencontainers.image.$1\"}}" "$id-inspect"
}
expect_label() {
    got=$(label "$1")
    [ "$got" = "$2" ] || fail "the label $1 is '$got', not '$2'"
}
expect_label title modbus-cli
expect_label vendor Monindo
expect_label licenses AGPL-3.0-only
expect_label source https://github.com/monindo/modbus-cli
for name in description version revision created base.name; do
    [ -n "$(label "$name")" ] || fail "the label $name is not there"
done
[ -z "$version" ] || expect_label version "$version"
ok "user and labels"

# 3. The configuration
contained run --rm -v "$work/conf:/etc/modbus:ro" "$image" serve /etc/modbus/serve.yaml --check > "$work/check" 2>&1 \
    || fail "serve --check: $(cat "$work/check")"
ok "serve --check"

# 4. The default command of the image serves a value to another container
docker network create --label "modbus-smoke=$id" "$network" > /dev/null || fail "cannot create a network"
contained run -d --name "$server" --network "$network" -v "$work/conf:/etc/modbus:ro" "$image" > /dev/null \
    || fail "the server does not start"
wait_for 21
ok "serve answers another container"

# 5. The server refuses a write. Exit status 4 is the answer of the device; 5 is a refusal of the client itself.
client write hr:0 77 --yes > "$work/write" 2>&1
code=$?
[ $code -eq 4 ] || fail "a write gives exit status $code, not 4: $(cat "$work/write")"
reads 21 || fail "the value changed after a refused write: $(cat "$work/read")"
ok "a write is refused"

# 6. Signals
sed 's/value: 21/value: 22/' "$here/smoke/serve.yaml" > "$work/conf/serve.yaml" || exit 1
docker kill -s HUP "$server" > /dev/null || fail "cannot send SIGHUP"
wait_for 22
ok "SIGHUP reloads"
docker stop -t 60 "$server" > /dev/null || fail "cannot stop the server"
code=$(docker inspect -f '{{.State.ExitCode}}' "$server")
[ "$code" = 143 ] || fail "docker stop gives exit status $code, not 143"
ok "docker stop gives 143"

echo "the image $image is good"
