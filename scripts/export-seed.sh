#!/usr/bin/env bash
# Exports the data of the three local databases (from docker compose) into seed/*.sql.gz.
# The Hugging Face container restores these files on every start (docker/restore-seed.sh), so the demo
# account and the pre-indexed repository survive restarts of the ephemeral disk.
#
# Workflow:  docker compose up -d --build  ->  scripts/seed-demo.sh  ->  scripts/export-seed.sh  ->  git add seed
# Only the demo user should exist in the local database when you export (the dump contains password HASHES).
# Keep the demo repository small: Hugging Face rejects plain files over 10 MB.
set -euo pipefail
cd "$(dirname "$0")/.."
mkdir -p seed

for db in nopilot_users nopilot_repositories nopilot_ai; do
  echo "exporting $db ..."
  docker compose exec -T db pg_dump -U postgres --data-only --column-inserts --on-conflict-do-nothing --no-owner "$db" \
    | gzip -9 > "seed/$db.sql.gz"
done

ls -l seed
for f in seed/*.sql.gz; do
  size=$(wc -c < "$f")
  if [ "$size" -gt 9000000 ]; then echo "WARNING: $f is over 9 MB; use a smaller demo repository." >&2; fi
done
echo "Seed exported. Commit the seed/ folder."
