#!/usr/bin/env bash
# Validates configuration, applies free-tier defaults, then hands over to supervisord.
set -euo pipefail

require() {
  if [ -z "${!1:-}" ]; then
    echo "FATAL: environment variable $1 is not set. $2" >&2
    exit 1
  fi
}

export SPRING_PROFILES_ACTIVE="${SPRING_PROFILES_ACTIVE:-prod}"

require JWT_SECRET "All services must share the same Base64 secret. Generate one: openssl rand -base64 32"
if [ "$SPRING_PROFILES_ACTIVE" != "local" ]; then
  require GROQ_API_KEY "Free key: https://console.groq.com/keys (or use SPRING_PROFILES_ACTIVE=local for Ollama chat)."
fi

# --- database -------------------------------------------------------------------------------------
export DB_MODE="${DB_MODE:-embedded}"
if [ "$DB_MODE" = "embedded" ]; then
  # PostgreSQL + pgvector inside this container (localhost only). Needed on Hugging Face Spaces, which only
  # allows outbound ports 80/443/8080, so an external Postgres on 5432 is unreachable there.
  export DB_USERNAME="postgres"
  export DB_PASSWORD="${DB_PASSWORD:-embedded-localhost-only}"
  export USER_DB_URL="jdbc:postgresql://127.0.0.1:5432/nopilot_users"
  export REPO_DB_URL="jdbc:postgresql://127.0.0.1:5432/nopilot_repositories"
  export AI_DB_URL="jdbc:postgresql://127.0.0.1:5432/nopilot_ai"
else
  require USER_DB_URL "JDBC URL of nopilot_users (add ?sslmode=require for Neon)."
  require REPO_DB_URL "JDBC URL of nopilot_repositories."
  require AI_DB_URL   "JDBC URL of nopilot_ai (needs the pgvector extension)."
  require DB_USERNAME "Database user."
  require DB_PASSWORD "Database password."
fi

# --- service wiring and free-tier limits (override any of these via Space variables) -----------------
export REPOSITORY_SERVICE_URL="${REPOSITORY_SERVICE_URL:-http://127.0.0.1:8082}"
export OLLAMA_BASE_URL="${OLLAMA_BASE_URL:-http://127.0.0.1:11434}"
export INGEST_ASYNC="${INGEST_ASYNC:-true}"
export AI_INGEST_ASYNC="${AI_INGEST_ASYNC:-true}"
export INGEST_MAX_FILES="${INGEST_MAX_FILES:-80}"
export INGEST_MAX_FILE_BYTES="${INGEST_MAX_FILE_BYTES:-51200}"
export INGEST_MAX_TOTAL_BYTES="${INGEST_MAX_TOTAL_BYTES:-1048576}"
export AI_MAX_FILE_BYTES="${AI_MAX_FILE_BYTES:-51200}"
export AI_DAILY_CHAT="${AI_DAILY_CHAT:-40}"
export AI_DAILY_GUIDE="${AI_DAILY_GUIDE:-5}"
export AI_DAILY_INGEST="${AI_DAILY_INGEST:-6}"
export AI_GLOBAL_DAILY_CHAT="${AI_GLOBAL_DAILY_CHAT:-400}"

# --- memory: three JVMs + Postgres + Ollama must fit comfortably in 16 GB -----------------------------
export USER_HEAP="${USER_HEAP:-256m}"
export REPO_HEAP="${REPO_HEAP:-320m}"
export AI_HEAP="${AI_HEAP:-448m}"

# Optional diagnostic: EGRESS_CHECK="host:port" prints whether this container can reach that endpoint
# (e.g. EGRESS_CHECK=ep-xxxx.neon.tech:5432). Hugging Face Spaces only allows outbound ports 80, 443 and 8080.
if [ -n "${EGRESS_CHECK:-}" ]; then
  if timeout 8 bash -c "echo > /dev/tcp/${EGRESS_CHECK%%:*}/${EGRESS_CHECK##*:}" 2>/dev/null; then
    echo "[egress] $EGRESS_CHECK is REACHABLE"
  else
    echo "[egress] $EGRESS_CHECK is NOT reachable from this container"
  fi
fi

mkdir -p /tmp
echo "[nopilot] profile=$SPRING_PROFILES_ACTIVE db=$DB_MODE async-ingest=$INGEST_ASYNC/$AI_INGEST_ASYNC"
exec /usr/bin/supervisord -n -c /app/docker/supervisord.conf
