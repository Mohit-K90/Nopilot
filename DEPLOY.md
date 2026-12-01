# Deploying NoPilot for free (Hugging Face Spaces)

Everything below costs $0 and needs no credit card. Do the steps in order.

## 0. Read this first: why the database is *inside* the container

Hugging Face Spaces only allow **outbound connections on ports 80, 443 and 8080**. A hosted Postgres such as Neon listens on
**5432**, so the Space may not be able to reach it (reports are mixed, and it has been blocked again after being opened). So the default
setup runs **PostgreSQL 16 + pgvector inside the container** (`DB_MODE=embedded`). The trade-off: the disk is ephemeral, so anything users
create disappears when the Space restarts. The demo account and one pre-indexed repository are restored from `seed/` on every start, which
makes this invisible for a portfolio demo.

If you want Neon anyway (or you host somewhere that allows 5432, e.g. an Oracle ARM VM), see **Appendix A**.

---

## 1. Generate a NEW JWT secret

The old secret was committed in `user-service/application.yaml`, so it is in your git history and must be treated as **compromised**.

```bash
openssl rand -base64 32
```
Windows PowerShell:
```powershell
$b = New-Object byte[] 32; [Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($b); [Convert]::ToBase64String($b)
```
Copy the output; you will paste it as `JWT_SECRET` in step 4. (Old logins stop working: that is intended.)

## 2. Create a Groq API key (free chat model)

1. Go to https://console.groq.com and sign up (email or Google/GitHub, no card).
2. Open **API Keys** (https://console.groq.com/keys) -> **Create API Key** -> name it `nopilot` -> copy it (shown once).
3. Optional: check https://console.groq.com/docs/models for the current free models and https://console.groq.com/settings/limits for
   your rate limits. The default model is `llama-3.3-70b-versatile`; set `GROQ_MODEL` to change it.

## 3. (Optional) GitHub token

Without one, GitHub allows 60 API calls/hour per IP (shared by every visitor on the Space). Create a **classic token with no scopes** at
https://github.com/settings/tokens -> *Generate new token (classic)* -> leave all scopes unticked -> copy it as `GITHUB_TOKEN`.

## 4. Create the Hugging Face Space

1. Sign up at https://huggingface.co (free).
2. Click your avatar -> **New Space**.
3. Name it (e.g. `nopilot`), **License**: any, **Select the Space SDK: Docker -> Blank**, **Hardware: CPU basic · Free**, **Public**.
4. Click **Create Space**.
5. Open the Space -> **Settings** -> **Variables and secrets** -> **New secret** and add:
   * `JWT_SECRET` = the value from step 1
   * `GROQ_API_KEY` = the value from step 2
   * `GITHUB_TOKEN` = (optional) the value from step 3
6. (Optional) **New variable** entries to tune limits, e.g. `AI_DAILY_CHAT=40`, `GROQ_MODEL=...` (see `.env.example`).

## 5. Build the demo data locally (once)

This makes the demo instantly usable after every restart. You need Docker locally.

```bash
cp .env.example .env              # set JWT_SECRET (the new one) and GROQ_API_KEY
docker compose up -d --build      # first build takes several minutes
DEMO_EMAIL=demo@example.com DEMO_PASSWORD='pick-a-password' ./scripts/seed-demo.sh   # indexes a small public repo
./scripts/export-seed.sh          # writes seed/*.sql.gz
```
* Pick a **small** repository (`DEMO_REPO_URL=https://github.com/owner/repo`): Hugging Face rejects plain files over 10 MB and the
  script warns if a seed file gets near that. Only the demo user should exist in the local DB when you export.
* Chat needs the Groq key; the seed script itself does not call the LLM (embeddings are local).
* Put the demo email/password in your README so visitors can sign in (or let them register).

## 6. Push to the Space WITHOUT your old git history

Use a fresh orphan branch so the old secret in history never reaches Hugging Face.

```bash
git checkout --orphan hf-deploy
git rm -r --cached . -q           # start from an empty index
git add -A                        # .gitignore keeps .env and build output out; check `git status` before committing!
git commit -m "NoPilot: Hugging Face deployment"

git remote add space https://huggingface.co/spaces/<your-hf-username>/<space-name>
git push space hf-deploy:main --force
```
* When prompted: **username** = your Hugging Face username, **password** = an access token with **Write** role
  (https://huggingface.co/settings/tokens -> *New token* -> Write).
* `--force` is fine here: the Space repo is new and you own it. It does not touch your GitHub repository.
* Run `git status` and `git diff --cached --stat` before committing and make sure no `.env`, key or `.zip` is staged.
* Switch back to your normal branch afterwards: `git checkout main` (or your usual branch).

Also rotate anything else that ever lived in git history. To see whether the old secret is still there:
`git log -p --all -S'<first 6 characters of the old secret>' -- user-service/src/main/resources/application.yaml`

## 7. Wait for the build, then verify

1. The Space page shows **Building** (Maven + npm + the embedding model download: roughly 10-20 minutes the first time), then **Running**.
   If it says *Build error*, open the **Logs** tab -> **Build** and read the last red lines.
2. The container needs ~2-4 minutes to start three Spring Boot services on 2 free vCPUs. Until then the app shows
   "NoPilot is still starting up".
3. Open `https://<user>-<space>.hf.space/healthz` -> should print `ok`.
4. Open the Space URL, **Register**, **Connect** a small public repo, wait for *Ready*, press **Build AI index**, then use the
   **AI Assistant**. Or sign in as the demo user: the pre-indexed repository should already be there and answering.
5. If something is wrong, **Logs -> Container** shows each process prefixed (`[user-service]`, `[postgres]`, `[seed]`...).

## 8. Keep it awake (optional)

Free Spaces go to sleep after a period of inactivity (check the current rule in the Hugging Face docs; it has been ~48 hours) and wake on
the next visit with a cold start. To avoid a cold start for visitors, add a free uptime monitor (e.g. UptimeRobot, 5-minute interval) that
requests `https://<user>-<space>.hf.space/healthz`. A restart still resets the database to the seed.

## Free-tier limits (be honest in your README)

* **Cold starts:** 2-4 minutes after sleep or a rebuild.
* **Ephemeral disk:** user data is lost on every restart; only the seeded demo returns.
* **CPU only:** embeddings run on 2 shared vCPUs (indexing a small repo takes minutes). That is why defaults cap repositories at
  80 files / 1 MB.
* **Groq free tier:** per-minute and per-day request/token limits that change over time. The app caps questions per user per day
  (`AI_DAILY_CHAT`) and across all users (`AI_GLOBAL_DAILY_CHAT`) so one visitor cannot exhaust it; when Groq itself rate-limits, the
  user sees an error and can retry.
* **GitHub:** 60 unauthenticated calls/hour shared by everyone unless you set `GITHUB_TOKEN`.
* **Rate limiting:** nginx limits are per client IP as reported by Hugging Face's proxy (header-based, so forgeable); the daily
  per-user caps inside the app are the real protection.
* **Public repositories only**, and the Space URL is public: do not index code you would not publish.

---

## Appendix A: use Neon instead of the embedded database

Only if the Space can actually reach your database. First test it: add the Space variable `EGRESS_CHECK=<neon-host>:5432` and read the
container log: it prints `REACHABLE` or `NOT reachable`. If it is not reachable, stay on the embedded database.

1. https://neon.com -> sign up (free) -> **Create project** (pick a region near the Space).
2. In the project: **Databases** -> **New database** three times: `nopilot_users`, `nopilot_repositories`, `nopilot_ai`.
3. **SQL Editor**, choose the `nopilot_ai` database, run: `CREATE EXTENSION IF NOT EXISTS vector;` (also `hstore` and `"uuid-ossp"`).
4. **Connection details** -> use the **direct** (not "pooled") host. Build the JDBC URLs (note `jdbc:` and `sslmode=require`):
   `jdbc:postgresql://<host>/nopilot_users?sslmode=require`, and the same for `nopilot_repositories` and `nopilot_ai`.
5. Space secrets/variables: `DB_MODE=external`, `USER_DB_URL`, `REPO_DB_URL`, `AI_DB_URL`, `DB_USERNAME`, `DB_PASSWORD`.
6. Free Neon scales to zero (first connection after idle takes a few seconds; the services wait up to 60 s at startup) and has a small
   storage quota (0.5 GB per project at the time of writing). Seed with `BASE_URL=https://<user>-<space>.hf.space ./scripts/seed-demo.sh`.

## Appendix B: if Hugging Face does not work for you

The closest free alternative with no port restrictions is an **Oracle Cloud Always Free ARM VM** (needs a card for identity verification
only). Run `docker compose up -d --build` there with `DB_MODE=embedded` or an external Postgres, and put a free TLS front (e.g. Caddy or
Cloudflare Tunnel) in front of port 7860.
