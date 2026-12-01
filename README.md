
# NoPilot

**Understand with AI. Engineer without it.**

## Demo

### Watch on GitHub
[
YOUR-GITHUB-VIDEO-ATTACHMENT-URL](https://github.com/user-attachments/assets/fd41c11b-719d-43f4-bd2c-3e64e93f70c7)

### Watch on YouTube

<div align="center">
  <a href="https://www.youtube.com/watch?v=jZyWzNCkJ20">
    <img src="https://img.youtube.com/vi/jZyWzNCkJ20/maxresdefault.jpg"
         alt="NoPilot YouTube Demo"
         width="800">
  </a>
  <p><i>▶ Watch on YouTube</i></p>
</div>

---

NoPilot helps developers understand unfamiliar GitHub repositories. Connect a repository, let NoPilot fetch and index its contents, and then ask questions in plain language.

Answers are grounded in the actual source code, with citations to the files and line ranges used to generate them. Requests to write, modify, or generate code are explicitly declined.

**NoPilot is an understanding tool, not a code generator.**

---

## Architecture

```mermaid
flowchart LR
    U["Browser<br/>React 19 + TypeScript"] -->|"/api/* (same origin)"| N["nginx :7860<br/>Static files, rate limits"]

    N -->|"/api/auth, /api/users"| US["user-service :8081<br/>JWT, accounts"]
    N -->|"/api/repositories"| RS["repository-service :8082<br/>GitHub fetch + filter"]
    N -->|"/api/ai"| AI["ai-service :8083<br/>Chunk, embed, retrieve, answer"]

    RS -->|"REST API (443)"| GH[("GitHub")]
    AI -->|"Source files, caller's JWT"| RS

    AI -->|"Embeddings"| OL["Ollama (CPU)<br/>nomic-embed-text<br/>768 dimensions"]
    AI -->|"Chat completions"| GQ[("Groq API<br/>OpenAI-compatible")]

    US --> PG[("PostgreSQL 16 + pgvector")]
    RS --> PG
    AI --> PG
```

### Deployment architecture

NoPilot runs in a single container with multiple processes managed by Supervisor:

- **nginx:** Serves the frontend and handles API routing and rate limiting.
- **user-service:** Handles authentication, JWT generation, and accounts.
- **repository-service:** Fetches, filters, and manages GitHub repositories.
- **ai-service:** Handles chunking, embeddings, retrieval, and AI-powered answers.
- **PostgreSQL + pgvector:** Stores application data, repository metadata, and vector embeddings.
- **Ollama:** Runs local embedding models.

### AI providers

NoPilot supports two configurations:

| Configuration | Embeddings | Chat completions |
|---|---|---|
| Default | Local Ollama | Groq API |
| Local | Local Ollama | Local Ollama |

The default configuration uses Groq's free OpenAI-compatible API for chat completions.

The local profile runs both embedding and chat models through Ollama, allowing the application to operate without an external AI API.

---

## Getting Started

### Prerequisites

For Docker deployment:

- Docker
- Docker Compose
- A Groq API key (default profile)

For local development:

- Java (compatible with the project's Spring Boot version)
- Maven
- Node.js and npm
- PostgreSQL 16 with pgvector
- Ollama

### Option A: Run using Docker

The production Docker image runs the complete application.

**1. Clone the repository**

```bash
git clone <your-repository-url>
cd nopilot
```

**2. Configure environment variables**

```bash
cp .env.example .env
```

Set the required values in `.env`:

- `JWT_SECRET` — Generate using `openssl rand -base64 32`.
- `GROQ_API_KEY` — Your Groq API key.

**3. Build and start the application**

```bash
docker compose up --build
```

**4. Open NoPilot**

Visit:

```text
http://localhost:7860
```

**5. (Optional) Seed demo data**

```bash
./scripts/seed-demo.sh
```

The demo seed script uses the following environment variables:

- `DEMO_EMAIL`
- `DEMO_PASSWORD`

---

### Option B: Run entirely locally (Ollama)

This configuration does not require an external AI API key.

**1. Install the required Ollama models**

```bash
ollama pull qwen2.5:3b
ollama pull nomic-embed-text
```

**2. Set up PostgreSQL**

Create the following databases:

```sql
CREATE DATABASE nopilot_users;
CREATE DATABASE nopilot_repositories;
CREATE DATABASE nopilot_ai;
```

Enable the pgvector extension in the AI database:

```sql
CREATE EXTENSION vector;
```

**3. Configure environment variables**

```bash
export JWT_SECRET=$(openssl rand -base64 32)
export DB_PASSWORD=your_database_password
```

Configure the remaining database and application variables as required by `.env.example`.

**4. Start the backend services**

Run each service in a separate terminal.

User service:

```bash
cd user-service
./mvnw spring-boot:run
```

Repository service:

```bash
cd repository-service
./mvnw spring-boot:run
```

AI service:

```bash
cd ai-service
SPRING_PROFILES_ACTIVE=local ./mvnw spring-boot:run
```

**5. Start the frontend**

```bash
cd frontend
npm install
npm run dev
```

The frontend will be available at:

```text
http://localhost:5173
```

API requests are proxied through Vite during local development.

---

## Engineering Highlights

### 1. Hybrid Retrieval with Reciprocal Rank Fusion

Pure vector similarity is not always sufficient for code-related questions.

For example:

- Where does the application start?
- What does `AuthController` do?
- Where is authentication handled?

NoPilot combines multiple retrieval strategies:

- Vector similarity search.
- File and class-name matching.
- Keyword matching.

The results are merged using **Reciprocal Rank Fusion (RRF)** to improve retrieval relevance.

### 2. Query Planning Without LLM Calls

Before retrieving relevant code, NoPilot performs lightweight query analysis using conventional application logic.

This includes:

- Intent classification (overview, entry point, general).
- Identifier extraction.
- Follow-up question detection.

These operations run without an LLM call, reducing token consumption and unnecessary inference costs.

### 3. Repository Map

For repository overview questions, NoPilot generates a compact structural summary from the indexed repository.

The summary includes:

- Programming languages.
- Repository structure.
- Busiest directories.

This provides architectural context before retrieving individual code chunks.

### 4. Citation-Aware Answer Post-Processing

AI-generated answers are processed before being returned to the frontend.

The post-processing pipeline:

- Removes citations to context that was never provided to the model.
- Tracks whether each retrieved source was actually cited.
- Preserves source file paths and line ranges.
- Allows the frontend to link directly to the relevant source code.

This makes answers easier to verify against the original repository.

### 5. Token and Cost Optimization

NoPilot uses several techniques to keep inference costs under control:

- Capped retrieval context.
- Maximum chunks per file.
- Character-budget limits.
- Low-temperature generation.
- Bounded output length.
- No full conversation history replay.
- Only the previous question is used to provide follow-up context.
- Code-writing requests are rejected before any model call.

### 6. Security by Default

Security is enforced across service boundaries.

- Shared-secret JWT authentication.
- Repository ownership is re-checked by every service.
- Requests for another user's repositories return HTTP 404.
- AI retrieval is scoped by both repository ID and owner.
- Model-generated content is rendered without raw HTML.

### 7. Production-Oriented Behaviour

NoPilot includes infrastructure and operational safeguards:

- Background repository ingestion.
- Pollable ingestion status.
- Crash recovery for ingestion jobs.
- Jobs do not remain stuck in `INGESTING` after failures.
- Per-user daily usage quotas.
- nginx rate limiting.
- Separate Spring profiles for local and production environments.

### 8. Testing

The project includes unit, integration, and browser-level tests.

Unit tests cover:

- Code chunking.
- Repository file filtering.
- Retrieval planning.
- Reciprocal Rank Fusion.
- Answer post-processing.
- Usage quotas.
- Repository ownership and isolation.

Browser tests cover frontend workflows in both synchronous and background-ingestion modes.

---

## Configuration

All application settings are managed through environment variables.

Refer to `.env.example` for the complete configuration.

| Variable | Purpose |
|---|---|
| `JWT_SECRET` | Base64-encoded shared secret used by all services (required). |
| `GROQ_API_KEY` | Groq API key for chat completions. |
| `GROQ_MODEL` | Chat model used by the Groq provider. |
| `GITHUB_TOKEN` | Optional GitHub token to increase API rate limits. |
| `DB_MODE` | Database configuration mode (`embedded` by default or `external`). |
| `USER_DB_URL` | User service JDBC connection URL. |
| `REPO_DB_URL` | Repository service JDBC connection URL. |
| `AI_DB_URL` | AI service JDBC connection URL. |
| `DB_USERNAME` | PostgreSQL username. |
| `DB_PASSWORD` | PostgreSQL password. |
| `INGEST_*` | Repository ingestion size and resource limits. |
| `AI_DAILY_*` | Per-user daily AI usage limits. |

**Note:** `GROQ_API_KEY` and `GROQ_MODEL` are required for the default configuration but are not required when running with `SPRING_PROFILES_ACTIVE=local`.

---

## Known Limitations

- Only public GitHub repositories are supported.
- Repository ingestion is subject to configured size limits.
- The AI service does not yet expose an endpoint for deleting an indexed repository.
- Answer quality depends on the selected chat model and the quality of the retrieved context.

---

## Tech Stack

| Category | Technologies |
|---|---|
| Frontend | React 19, TypeScript |
| Backend | Java, Spring Boot |
| Database | PostgreSQL 16, pgvector |
| Embeddings | Ollama, nomic-embed-text |
| Chat Completion | Groq API, Ollama |
| Retrieval | Vector similarity, keyword matching, Reciprocal Rank Fusion |
| Infrastructure | Docker, Docker Compose, nginx, Supervisor |
| Testing | JUnit, Spring Boot Test, frontend browser tests |

---

**NoPilot — Understand the codebase before you change it.**
