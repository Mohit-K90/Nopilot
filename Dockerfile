# NoPilot: one container for Hugging Face Spaces (Docker SDK, free CPU tier, app_port 7860).
#   nginx :7860  ->  static frontend  +  /api/* reverse proxy
#   user-service :8081, repository-service :8082, ai-service :8083   (Spring Boot, Java 17)
#   PostgreSQL 16 + pgvector (embedded, localhost only)   +   Ollama (nomic-embed-text embeddings only)
# Chat completions go to Groq's free API (profile "prod"); no GPU needed.

# ---------- 1. Java services ----------
FROM maven:3.9-eclipse-temurin-17 AS jars
WORKDIR /build
COPY user-service/pom.xml user-service/pom.xml
COPY repository-service/pom.xml repository-service/pom.xml
COPY ai-service/pom.xml ai-service/pom.xml
# Warm the dependency cache (best effort) so source edits do not re-download everything.
RUN for s in user-service repository-service ai-service; do mvn -B -q -f $s/pom.xml dependency:go-offline || true; done
COPY user-service/src user-service/src
COPY repository-service/src repository-service/src
COPY ai-service/src ai-service/src
# Tests run in CI / locally (`./mvnw test`); the image build only packages.
RUN for s in user-service repository-service ai-service; do mvn -B -q -f $s/pom.xml -Dmaven.test.skip=true package; done \
 && mkdir -p /out \
 && for s in user-service repository-service ai-service; do \
      cp "$(ls $s/target/*.jar | grep -v '\.original$' | head -n 1)" /out/$s.jar; \
    done

# ---------- 2. Frontend ----------
FROM node:22-alpine AS web
WORKDIR /web
COPY frontend/package.json frontend/package-lock.json* ./
RUN if [ -f package-lock.json ]; then npm ci; else npm install; fi
COPY frontend/ ./
# Same-origin API (nginx proxies /api), so no API URL is baked in. Type checking: `npm run typecheck`.
RUN npx vite build

# ---------- 3. Ollama binary (CPU) ----------
FROM ollama/ollama:latest AS ollama

# ---------- 4. Runtime: Debian + PostgreSQL 16 + pgvector ----------
FROM pgvector/pgvector:pg16
ENV DEBIAN_FRONTEND=noninteractive
RUN apt-get update \
 && apt-get install -y --no-install-recommends openjdk-17-jre-headless nginx supervisor curl ca-certificates procps \
 && rm -rf /var/lib/apt/lists/*

COPY --from=ollama /usr/bin/ollama /usr/bin/ollama
COPY --from=ollama /usr/lib/ollama /usr/lib/ollama
# Embeddings run on CPU: drop GPU runtimes to keep the image small (no-op if the folders do not exist).
RUN find /usr/lib/ollama -maxdepth 1 \( -name 'cuda*' -o -name 'rocm*' -o -name 'vulkan*' \) -exec rm -rf {} + || true

# Hugging Face runs containers as uid 1000.
RUN useradd -m -u 1000 user

# Bake the embedding model into the image (pulled once at build time, not on every start).
ENV OLLAMA_MODELS=/opt/ollama/models
RUN mkdir -p "$OLLAMA_MODELS" \
 && (ollama serve >/tmp/ollama-build.log 2>&1 &) \
 && for i in $(seq 1 60); do curl -fsS http://127.0.0.1:11434/api/tags >/dev/null 2>&1 && break; sleep 1; done \
 && ollama pull nomic-embed-text \
 && pkill ollama || true
RUN test -n "$(ls -A /opt/ollama/models/manifests 2>/dev/null)" && chown -R user:user /opt/ollama

ENV HOME=/home/user \
    OLLAMA_HOST=127.0.0.1:11434 \
    OLLAMA_KEEP_ALIVE=24h \
    OLLAMA_NUM_PARALLEL=1 \
    OLLAMA_MAX_LOADED_MODELS=1 \
    SPRING_PROFILES_ACTIVE=prod

COPY --from=jars /out /app/jars
COPY --from=web /web/dist /app/web
COPY docker /app/docker
COPY seed /app/seed
# Strip any Windows line endings that slipped in (a CRLF shebang makes the scripts fail).
RUN sed -i 's/\r$//' /app/docker/*.sh /app/docker/*.conf \
 && chmod +x /app/docker/*.sh && chown -R user:user /app

USER user
WORKDIR /app
EXPOSE 7860
HEALTHCHECK --interval=30s --timeout=5s --start-period=300s --retries=5 CMD /app/docker/healthcheck.sh
# Replace the base image's postgres entrypoint.
ENTRYPOINT ["/app/docker/entrypoint.sh"]
CMD []
