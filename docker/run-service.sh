#!/usr/bin/env bash
# Starts one Spring Boot jar after its dependencies accept connections.
#   run-service.sh <name> <port> <heap> [host:port ...]
set -euo pipefail
name="$1"; port="$2"; heap="$3"; shift 3

wait_for() {
  local host="${1%%:*}" p="${1##*:}"
  for _ in $(seq 1 240); do
    if (echo > "/dev/tcp/$host/$p") 2>/dev/null; then return 0; fi
    sleep 2
  done
  echo "[$name] gave up waiting for $host:$p" >&2
  return 1
}

if [ "${DB_MODE:-embedded}" = "embedded" ]; then
  wait_for 127.0.0.1:5432
fi
for dependency in "$@"; do
  echo "[$name] waiting for $dependency"
  wait_for "$dependency"
done

echo "[$name] starting on :$port (heap $heap)"
exec java \
  -Xmx"$heap" -Xss512k \
  -XX:+UseSerialGC -XX:MaxMetaspaceSize=192m -XX:TieredStopAtLevel=1 \
  -XX:+ExitOnOutOfMemoryError \
  -Djava.security.egd=file:/dev/./urandom \
  -jar "/app/jars/$name.jar" --server.port="$port"
