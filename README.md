---
title: NoPilot
emoji: 🧭
colorFrom: green
colorTo: gray
sdk: docker
app_port: 7860
pinned: false
short_description: Understand any GitHub codebase with RAG. Explains, never writes.
---

# NoPilot

**Understand with AI. Engineer without it.**

NoPilot helps developers understand unfamiliar GitHub repositories. Connect a repo, let NoPilot fetch and index it, then ask
questions in plain language. Answers come from the actual code, cite the files and line ranges they used, and
requests to *write or change* code are declined: it is an understanding tool, not a code generator.

## Live demo

> **Live URL:** `https://<your-hf-username>-<space-name>.hf.space` (add it here after deploying: see [DEPLOY.md](DEPLOY.md))
> **Demo login:** create it with `scripts/seed-demo.sh` and publish the credentials here if you want visitors to skip registration.

The public demo runs on free tiers only, so expect: a ~1-3 minute cold start, daily question limits, small repositories only, and
user-created data that resets when the container restarts (a pre-indexed demo repository is restored on every start).

## Architecture

```mermaid
flowchart LR
    U["Browser<br/>React 19 + TypeScript"] -->|"/api/*  (same origin)"| N["nginx :7860<br/>static files, rate limits"]
    N -->|"/api/auth, /api/users"| US["user-service :8081<br/>JWT, accounts"]
    N -->|"/api/repositories"| RS["repository-service :8082<br/>GitHub fetch + filter"]
    N -->|"/api/ai"| AI["ai-service :8083<br/>chunk, embed, retrieve, answer"]
    RS -->|"REST API (443)"| GH[("GitHub")]
    AI -->|"source files, caller's JWT"| RS
    AI -->|"embeddings"| OL["Ollama (CPU)<br/>nomic-embed-text, 768-dim"]
    AI -->|"chat completions"| GQ[("Groq free API<br/>OpenAI-compatible")]
    US --> PG[("PostgreSQL 16 + pgvector")]
    RS --> PG
    AI --> PG
```

One container, several processes (supervisord): nginx, three Spring Boot services, PostgreSQL with pgvector, and Ollama (embeddings
only). Chat completions use Groq's free OpenAI-compatible API in the default profile; the `local` profile runs chat in Ollama too, so
the whole project still works with **no external service at all**.

## Run locally

### Option A: the production image with Docker (needs a free Groq key)

```bash
cp .env.example .env          # set JWT_SECRET (openssl rand -base64 32) and GROQ_API_KEY
docker compose up --build     # first build pulls the embedding model; takes a while
# open http://localhost:7860
./scripts/seed-demo.sh        # optional: DEMO_EMAIL=... DEMO_PASSWORD=... creates a demo account + indexed repo
```

### Option B: everything local, no API key (Ollama only)

```bash
ollama pull qwen2.5:3b && ollama pull nomic-embed-text      # ~2 GB, runs on a 4 GB GPU / 16 GB RAM laptop
# PostgreSQL with pgvector on localhost; create nopilot_users, nopilot_repositories, nopilot_ai (CREATE EXTENSION vector in the last)
export JWT_SECRET=$(openssl rand -base64 32) DB_PASSWORD=...
(cd user-service && ./mvnw spring-boot:run) &
(cd repository-service && ./mvnw spring-boot:run) &
(cd ai-service && SPRING_PROFILES_ACTIVE=local ./mvnw spring-boot:run) &
(cd frontend && npm install && npm run dev)                 # http://localhost:5173, API proxied by Vite
```

### Tests

```bash
(cd user-service && ./mvnw test) ; (cd repository-service && ./mvnw test) ; (cd ai-service && ./mvnw test)
(cd frontend && npm run typecheck && npm run build)
```
`@SpringBootTest` context tests need PostgreSQL and are opt-in: `NOPILOT_INTEGRATION_TESTS=true ./mvnw test`.

## Engineering highlights

* **Hybrid retrieval with rank fusion.** Vector similarity, file/class-name matching and keyword matching are merged with
  Reciprocal Rank Fusion. Plain vector search is poor at "where does it start?" or "what does `AuthController` do?".
* **Query planning without an LLM call.** Intent (overview / entry point / general), identifier extraction and follow-up
  detection run as plain code, so they cost no tokens.
* **Repo map.** Overview questions get a compact layout summary (languages, busiest folders) built from the index.
* **Answer post-processing.** Citations to context that was never sent are removed; each source is flagged as cited or not, and the UI
  links every source to the exact file and line range.
* **Token and cost discipline.** Capped context (chunks per file, character budget), low temperature, bounded output, no history
  replay (only the previous *question* helps follow-ups), and requests to write code are refused before any model call.
* **Safe by default.** Shared-secret JWT, repository ownership re-checked in every service, other users' repositories return 404,
  AI answers are scoped by repository AND owner, model output is rendered without raw HTML.
* **Production behaviour.** Background ingestion with pollable status and crash recovery (jobs never stay `INGESTING`), per-user
  daily quotas, nginx rate limits, Spring profiles (`local`, `prod`).
* **Tests.** Unit tests for chunking, filtering, retrieval planning, rank fusion, post-processing, quotas and repository isolation;
  browser tests of the UI flows, in both synchronous and background-ingestion modes.

## Configuration

All settings are environment variables: see [.env.example](.env.example). Nothing secret is committed.

| Variable | Purpose |
|---|---|
| `JWT_SECRET` | Base64 secret shared by all services (required) |
| `GROQ_API_KEY`, `GROQ_MODEL` | Chat provider (required unless `SPRING_PROFILES_ACTIVE=local`) |
| `GITHUB_TOKEN` | Optional, raises the GitHub API limit |
| `DB_MODE` | `embedded` (default) or `external` (then `USER_DB_URL`, `REPO_DB_URL`, `AI_DB_URL`, `DB_USERNAME`, `DB_PASSWORD`) |
| `INGEST_*`, `AI_DAILY_*` | Ingestion size limits and per-user daily caps |

## Known limits

Public repositories only; ingestion is limited by size (defaults suit free tiers); the AI Service has no endpoint to delete an
index yet; answer quality depends on the model behind the API key.
