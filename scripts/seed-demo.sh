#!/usr/bin/env bash
# Creates the demo account, connects one small public repository and indexes it, using only the public API.
# Works against local compose (default) or a live Space (BASE_URL=https://<user>-<space>.hf.space).
#
#   DEMO_EMAIL=demo@example.com DEMO_PASSWORD='choose-a-password' ./scripts/seed-demo.sh
#
# Credentials come from the environment: nothing is stored in the repository.
set -euo pipefail

BASE_URL="${BASE_URL:-http://localhost:7860}"
: "${DEMO_EMAIL:?Set DEMO_EMAIL}"
: "${DEMO_PASSWORD:?Set DEMO_PASSWORD (8+ characters)}"
DEMO_USERNAME="${DEMO_USERNAME:-demo}"
DEMO_REPO_URL="${DEMO_REPO_URL:-https://github.com/spring-guides/gs-rest-service}"
TIMEOUT="${SEED_TIMEOUT_SECONDS:-900}"
TOKEN=""

field() { sed -n "s/.*\"$1\":\"\\([^\"]*\\)\".*/\\1/p" | head -n 1; }

# http METHOD PATH [JSON]  ->  sets $CODE and $BODY
http() {
  local method="$1" path="$2" payload="${3:-}" out
  local args=(-sS -X "$method" "$BASE_URL$path" -H 'Accept: application/json' -w $'\n%{http_code}')
  [ -n "$TOKEN" ] && args+=(-H "Authorization: Bearer $TOKEN")
  [ -n "$payload" ] && args+=(-H 'Content-Type: application/json' -d "$payload")
  out="$(curl "${args[@]}")" || { echo "Cannot reach $BASE_URL" >&2; exit 1; }
  CODE="${out##*$'\n'}"
  BODY="${out%$'\n'*}"
}

echo "== Demo account ($DEMO_EMAIL) on $BASE_URL"
http POST /api/auth/register "{\"username\":\"$DEMO_USERNAME\",\"email\":\"$DEMO_EMAIL\",\"password\":\"$DEMO_PASSWORD\"}"
if [ "$CODE" != "201" ]; then
  echo "   already registered (HTTP $CODE): signing in instead"
  http POST /api/auth/login "{\"email\":\"$DEMO_EMAIL\",\"password\":\"$DEMO_PASSWORD\"}"
  [ "$CODE" = "200" ] || { echo "Login failed (HTTP $CODE): $BODY" >&2; exit 1; }
fi
TOKEN="$(printf '%s' "$BODY" | field token)"
[ -n "$TOKEN" ] || { echo "No token in response: $BODY" >&2; exit 1; }

echo "== Repository $DEMO_REPO_URL"
http POST /api/repositories "{\"githubUrl\":\"$DEMO_REPO_URL\"}"
if [ "$CODE" = "201" ]; then
  REPO_ID="$(printf '%s' "$BODY" | field repositoryId)"
else
  name="${DEMO_REPO_URL##*/}"; name="${name%.git}"
  http GET /api/repositories
  REPO_ID="$(printf '%s' "$BODY" | tr '{' '\n' | grep "\"repoName\":\"$name\"" | field id)"
fi
[ -n "$REPO_ID" ] || { echo "Could not determine the repository id (HTTP $CODE): $BODY" >&2; exit 1; }
echo "   id: $REPO_ID"

wait_for() { # description, path, expected-json-fragment, failure-json-fragment
  local deadline=$((SECONDS + TIMEOUT))
  while [ $SECONDS -lt $deadline ]; do
    http GET "$2"
    if printf '%s' "$BODY" | grep -q "$3"; then return 0; fi
    if printf '%s' "$BODY" | grep -q "$4"; then echo "   $1 FAILED: $BODY" >&2; return 1; fi
    sleep 3
  done
  echo "   timed out waiting for: $1" >&2; return 1
}

echo "== Fetching files from GitHub"
http POST "/api/repositories/$REPO_ID/ingest"
[ "$CODE" = "200" ] || [ "$CODE" = "409" ] || { echo "Ingest failed (HTTP $CODE): $BODY" >&2; exit 1; }
wait_for "GitHub fetch" "/api/repositories/$REPO_ID" '"status":"READY"' '"status":"FAILED"'

echo "== Building the AI index (embeddings run on CPU: this can take a few minutes)"
http POST "/api/ai/repositories/$REPO_ID/ingest"
[ "$CODE" = "200" ] || [ "$CODE" = "202" ] || { echo "AI ingest failed (HTTP $CODE): $BODY" >&2; exit 1; }
wait_for "AI index" "/api/ai/repositories/$REPO_ID/status" '"status":"READY"' '"status":"FAILED"'
echo "$BODY"

echo
echo "Done. Sign in at $BASE_URL as $DEMO_EMAIL and ask a question."
echo "To keep this demo across restarts of an ephemeral host, export it:  ./scripts/export-seed.sh"
