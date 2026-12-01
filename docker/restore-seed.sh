#!/usr/bin/env bash
# Loads the demo dataset (users, one indexed repository, its vectors) into the embedded database.
# The services create their own tables at startup, so each restore is retried until the tables exist.
# Files: /app/seed/<database>.sql.gz (or .sql), produced by scripts/export-seed.sh. Re-running is safe (ON CONFLICT DO NOTHING).
set -uo pipefail

if [ "${DB_MODE:-embedded}" != "embedded" ]; then exit 0; fi

PSQL=/usr/lib/postgresql/16/bin/psql
restored=0
for db in nopilot_users nopilot_repositories nopilot_ai; do
  file="/app/seed/$db.sql.gz"; reader="gunzip -c"
  if [ ! -s "$file" ]; then file="/app/seed/$db.sql"; reader="cat"; fi
  [ -s "$file" ] || continue
  ok=0
  for _ in $(seq 1 120); do
    if $reader "$file" | "$PSQL" -h 127.0.0.1 -U postgres -d "$db" -v ON_ERROR_STOP=1 --single-transaction -q >"/tmp/seed-$db.log" 2>&1; then
      echo "[seed] restored $db"; ok=1; restored=1; break
    fi
    sleep 5
  done
  [ "$ok" = 1 ] || echo "[seed] could not restore $db (last error: $(tail -n 1 "/tmp/seed-$db.log" 2>/dev/null))" >&2
done
[ "$restored" = 1 ] || echo "[seed] no seed files found: starting with an empty database"
exit 0
