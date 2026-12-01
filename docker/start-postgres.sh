#!/usr/bin/env bash
# Embedded PostgreSQL 16 + pgvector (DB_MODE=embedded). Data lives on the container's ephemeral disk and is
# rebuilt from /app/seed on every start (see restore-seed.sh).
set -euo pipefail

if [ "${DB_MODE:-embedded}" != "embedded" ]; then
  echo "[postgres] DB_MODE=${DB_MODE}: using an external database, embedded Postgres not started."
  exit 0
fi

PGBIN=/usr/lib/postgresql/16/bin
export PGDATA=/home/user/pgdata

if [ ! -s "$PGDATA/PG_VERSION" ]; then
  echo "[postgres] initialising a new cluster in $PGDATA"
  "$PGBIN/initdb" -D "$PGDATA" -U postgres --auth=trust --encoding=UTF8 >/dev/null
  cat >> "$PGDATA/postgresql.conf" <<CONF
listen_addresses = '127.0.0.1'
unix_socket_directories = '/tmp'
shared_buffers = 128MB
max_connections = 60
# The data is disposable (rebuilt from the seed on each start): trade durability for speed and disk.
fsync = off
synchronous_commit = off
full_page_writes = off
CONF
  "$PGBIN/pg_ctl" -D "$PGDATA" -w start >/dev/null
  for db in nopilot_users nopilot_repositories nopilot_ai; do
    "$PGBIN/createdb" -h /tmp -U postgres "$db"
  done
  "$PGBIN/psql" -h /tmp -U postgres -d nopilot_ai -v ON_ERROR_STOP=1 -q \
    -c 'CREATE EXTENSION IF NOT EXISTS vector' \
    -c 'CREATE EXTENSION IF NOT EXISTS hstore' \
    -c 'CREATE EXTENSION IF NOT EXISTS "uuid-ossp"'
  "$PGBIN/pg_ctl" -D "$PGDATA" -w stop >/dev/null
  echo "[postgres] databases created, pgvector enabled"
fi

exec "$PGBIN/postgres" -D "$PGDATA"
