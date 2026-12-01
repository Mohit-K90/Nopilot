# AI Service: what changed to make answers better

No new infrastructure, no extra LLM calls, no re-indexing needed.

## 1. The context window was never set (biggest fix)
Ollama's default context window is small. The system prompt, up to ~5 000 characters of code, the question and a
700-token answer could exceed it, and Ollama then drops the START of the prompt, which is where the instructions are.
`application.yaml` now sets `num-ctx: 8192` (about 0.3 GB extra VRAM for a 3B model), `num-predict: 900`, and larger
context budgets (12 candidates, 7 chunks, 3 per file, 7 500 characters).

## 2. Hybrid retrieval (`RetrievalService`, `QueryPlanner`, `RankFusion`)
Vector search alone handles "where does it start?" and "what does AuthController do?" badly. Now three signals are merged
with Reciprocal Rank Fusion:
* vector similarity (as before, but the query includes the previous question for short follow-ups),
* file-name matches: class/file names in the question, plus "anchor" files for overview questions (README, build
  file, config) and entry-point questions (`*Application.java`, `main.py`, `index.js`, ...),
* keyword matches on the chunk text (identifier-like words from the question).
All queries are scoped to the repository AND its owner; user text is sanitised and bound as parameters.

## 3. Follow-ups
`POST /api/ai/repositories/{id}/chat` accepts an optional `previousQuestion`. Only the previous QUESTION is used (for
retrieval and one line in the prompt). Earlier answers are never re-sent. Old clients that send only `question` still work.

## 4. Overview questions get a layout summary
For overview / entry-point questions a short "repository layout" (languages, busiest folders, built from indexed paths)
is added to the prompt. Other questions do not pay these tokens.

## 5. Citation clean-up (`AnswerPostProcessor`)
Citations like `[9]` when only 5 chunks were sent are removed; each source gets `cited: true/false`.

## 6. Transparency
The chat response now also contains `retrieval`: `{ intent, vectorHits, pathHits, keywordHits, chunksUsed, filesUsed }`.
`score` on each source is now a fused relevance score in (0,1], not raw cosine similarity.

## Compatibility
Response keys `repositoryId`, `answer`, `sources[citation, filePath, language, startLine, endLine, score]` are unchanged;
`cited`, `retrieval` and the request field `previousQuestion` are additions.

## Optional model upgrades (your 4 GB GPU)
`OLLAMA_CHAT_MODEL=qwen2.5-coder:3b` is code-tuned and the same size as `qwen2.5:3b`. Larger models (7B+) do not fit in
4 GB VRAM and run slowly. Compare answers on the same questions before changing models.

## Verification status
* `RetrievalLogicTest` (16 tests: planner, fusion, post-processing, repo map, ranked packing + repository isolation) was
  executed against the real classes (JDK only, JUnit stand-in): 16/16 passed.
* NOT executed here: the SQL in `AiIndexStore` (needs PostgreSQL), the Spring wiring, and answer quality (needs Ollama).
  Run `mvn clean test`, restart the service, and try: "Where does the application start?", "Explain the architecture",
  "What does <SomeClass> do?" followed by "and what does it depend on?".
