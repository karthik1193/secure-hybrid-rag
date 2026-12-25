# Secure Hybrid RAG

[![Deploy](https://github.com/karthik1193/secure-hybrid-rag/actions/workflows/deploy.yml/badge.svg)](https://github.com/karthik1193/secure-hybrid-rag/actions/workflows/deploy.yml)
[![Terraform](https://github.com/karthik1193/secure-hybrid-rag/actions/workflows/terraform.yml/badge.svg)](https://github.com/karthik1193/secure-hybrid-rag/actions/workflows/terraform.yml)

**Enterprise document Q&A with hybrid retrieval, cross-encoder reranking, PII redaction, role-based access control enforced in the database, and grounded LLM answers with citations. Running live on Google Cloud, provisioned with Terraform and deployed by GitHub Actions with canary releases.**

### ▶ [Try the live demo](https://secure-hybrid-rag-411939627747.us-central1.run.app)

Pick a persona (HR employee, HR manager, engineer, CEO), ask a question, or click **Compare personas** to ask the same question as everyone at once. No sign-up; demo tokens last 15 minutes.

![Same question, four personas: only the CEO can retrieve the acquisition memo](docs/images/demo-compare-juniper.png)

*Same question, four users. The acquisition memo is finance / executive-only, so Postgres row-level security removes it from everyone else's retrieval: the LLM never sees it, so it cannot leak it.*

Built with Java 21, Spring Boot 4, Spring AI, PostgreSQL + pgvector, Gemini on GCP, and local models via Ollama and Hugging Face TEI for development.

Most RAG demos answer *"can the model find the right paragraph?"*. Enterprise RAG has to answer two harder questions as well:

1. **Who is allowed to see that paragraph?** An HR policy, a salary band and an acquisition memo all live in the same index.
2. **What must never be stored or sent anywhere?** SSNs, emails and phone numbers inside source documents.

This project is a production-shaped answer to both, built phase by phase.

---

## Status

| Phase | Scope | Status |
|---|---|---|
| 1 | Spring Boot skeleton, pgvector Postgres in Docker, Flyway | ✅ Done |
| 2 | PDF ingestion, token chunking, department + clearance metadata per chunk | ✅ Done |
| 3 | Local embeddings (nomic-embed-text), HNSW index, PII redaction, structured logs, vector search | ✅ Done |
| 4 | Keyword search (Postgres full-text + GIN), Reciprocal Rank Fusion, cross-encoder reranking | ✅ Done |
| 4b | Retrieval evaluation in Python: recall@5 and MRR per search mode | ✅ Done |
| 5 | JWT roles mapped to **Postgres row-level security**, retrieval audit log | ✅ Done |
| 6 | Grounded answers with citations (Spring AI `ChatClient`), retrieval gate, input/output guardrails, OpenTelemetry tracing | ✅ Done (Langfuse export next) |
| 7 | Testcontainers integration tests, including access-leak tests (96 tests today) | ✅ Done |
| 8 | GitHub Actions CI, required status check on `main` | ✅ Done |
| 9 | [Live demo on GCP](#live-demo-on-gcp): Terraform, Cloud Run, Cloud SQL, Workload Identity Federation, canary deploys, demo logins, rate limits, cost guards | ✅ Done |

> **Access control is enforced by Postgres:** every search runs as the `rag_app` role with the caller's JWT claims, and a row-level security policy hides chunks outside their departments or above their clearance. See the [before/after example](#why-access-control-matters). Every search is recorded in an append-style audit table (who, when, mode, chunk ids).

---

## Live demo on GCP

**URL:** <https://secure-hybrid-rag-411939627747.us-central1.run.app>

### What to try

| Question | alice (hr / 1) | bob (hr / 2) | erin (engineering / 1) | ceo (all / 3) |
|---|---|---|---|---|
| What was the Juniper acquisition price? | not found | not found | not found | $31 million [1] |
| How long does a database failover take? | not found | not found | under 8 minutes [1] | under 8 minutes [1] |
| How often are root database credentials rotated? | not found | not found | not found (engineering, but clearance 3 doc) | every 30 days [1] |
| How many PTO days do employees get? | 22 days [1] | 22 days [1] | not found | 22 days [1] |

![Engineering runbook: only the engineer and the CEO get an answer](docs/images/demo-compare-failover.png)

### Deployment architecture

```mermaid
flowchart LR
    U[Browser<br/>static index.html] -->|POST /api/demo/login| CR
    U -->|Bearer JWT| CR
    subgraph GCP["Google Cloud (us-central1)"]
        CR[Cloud Run<br/>Spring Boot, scale 0..2<br/>JWT → rate limit → RLS → hybrid search → Gemini → guards]
        CR -->|Cloud SQL connector<br/>IAM, no public IP rules| SQL[(Cloud SQL Postgres 16<br/>pgvector, RLS, audit)]
        SM[Secret Manager<br/>db password, JWT secret,<br/>Gemini key] -.->|injected at start| CR
        AR[Artifact Registry<br/>immutable tags] -.-> CR
    end
    CR -->|chat + embeddings| GEM[Gemini API]
    subgraph CI["GitHub Actions"]
        PR[PR: tests + terraform plan] --> MAIN[main: tests → build image → canary deploy]
        MAIN -->|OIDC token| WIF[Workload Identity<br/>Federation]
        TF[main: terraform apply] -->|OIDC token| WIF
    end
    WIF -->|short-lived creds| AR
    WIF --> CR
```

### How it is built and shipped

| Piece | How |
|---|---|
| **Infrastructure as code** | Everything in [`terraform/`](terraform/): a bootstrap stack for the remote state bucket (versioned, `prevent_destroy`), and `envs/demo` for APIs, Artifact Registry, service accounts, Cloud SQL, Secret Manager, IAM, Cloud Run and Workload Identity Federation. |
| **No long-lived cloud keys** | GitHub Actions authenticates with **Workload Identity Federation**: GitHub's OIDC token is exchanged for short-lived Google credentials. The provider only accepts tokens from this repository; the Terraform-apply identity only from `refs/heads/main`. A fork cannot deploy. |
| **Least-privilege identities** | `rag-runtime` (Cloud Run: read its 3 secrets, connect to Cloud SQL), `github-deployer` (push images, deploy this one service), `tf-plan` (read-only, for PRs), `tf-apply` (main only). |
| **Terraform in CI** | [`terraform.yml`](.github/workflows/terraform.yml): `fmt` / `validate` / `plan` on every PR (plan shown in the job summary), `apply` on merge to `main`. No local applies. |
| **Canary releases with automatic rollback** | [`deploy.yml`](.github/workflows/deploy.yml): tests → image tagged with the git SHA → new revision with **no traffic** and its own tagged URL → smoke test → **10 %** of traffic → 2-minute watch (health checks + 5xx count from Cloud Logging) → **100 %**. Any failure routes traffic back to the previous revision. |
| **Two owners, no fights** | Terraform owns the shape of the service; the pipeline owns the image and the traffic split. `lifecycle.ignore_changes` keeps them apart, and also ignores the database's activation policy so a manual pause is never undone by an apply. |
| **Schema migrations** | Flyway runs on startup against Cloud SQL. Changes follow expand → backfill → contract, so old and new revisions can run side by side during a canary. Cloud SQL has no superuser, so V8 grants the app user `SET ROLE rag_app` explicitly. |
| **Secrets** | Generated or added outside Terraform files and chat, stored in Secret Manager, read by Cloud Run at instance start. Each environment has its own JWT secret. |

### Demo-specific security

| Control | Why |
|---|---|
| **Persona login** (`POST /api/demo/login`) | Visitors pick a persona **by name**; the server looks up its departments and clearance from config and signs a 15-minute token. Visitors can never choose their own claims. With a real identity provider this endpoint disappears (`rag.demo.enabled=false`). |
| **Upload is admin-only** | `POST /api/documents` requires the `documents:write` scope (`SCOPE_documents:write`). Demo tokens never carry it: high clearance means "may read more", not "may change what others read". |
| **Rate limits** (Bucket4j token buckets) | `/api/ask`: 10 per minute per user and 200 per day across all users (a hard ceiling on LLM calls, since demo identities are anonymous). Login: 5 per minute per client IP (last `X-Forwarded-For` entry, which Google appends). `429` + `Retry-After`. |
| **XSS-safe UI** | The page writes LLM answers and document titles with `textContent`, never `innerHTML`; tokens live in memory only. |
| **Cost guards** | Scale to zero, max 2 instances, Artifact Registry cleanup policy, $10 budget alert, documented pause/resume and teardown ([`docs/TEARDOWN.md`](docs/TEARDOWN.md)). |

### Differences from local development

| | Local | GCP demo |
|---|---|---|
| Chat model | `qwen2.5:3b` (Ollama) | `gemini-3.5-flash-lite` |
| Embeddings | `nomic-embed-text` with task prefixes | `gemini-embedding-001`, 768 dims (same column, re-ingested) |
| Reranker | TEI `bge-reranker-base` | off (RRF order); see [trade-offs](#known-trade-offs) |
| Config | `application.yaml` | + `application-gcp.yaml` (profile `gcp`) |

---

## Architecture

```mermaid
flowchart LR
    subgraph Ingestion["Ingestion: POST /api/documents"]
        PDF[PDF + department + clearance] --> R[PDF reader<br/>per page]
        R --> PII[PII redaction<br/>SSN, email, phone]
        PII --> S[Token splitter<br/>500 tokens]
        S --> E1[Embed<br/>nomic-embed-text<br/>'search_document: ']
        E1 --> DB[(PostgreSQL<br/>pgvector HNSW<br/>+ tsvector GIN)]
    end

    subgraph Retrieval["Retrieval: GET /api/search"]
        Q[Question] --> E2[Embed<br/>'search_query: ']
        Q --> KW[websearch_to_tsquery]
        E2 --> V[Vector top 20<br/>cosine via HNSW]
        KW --> K[Keyword top 20<br/>ts_rank_cd via GIN]
        V --> F[RRF fusion<br/>top 10]
        K --> F
        F --> RR[Cross-encoder rerank<br/>bge-reranker-base<br/>optional, fails open]
        RR --> OUT[Top k chunks]
    end

    DB --- V
    DB --- K
```

Every database read runs as the `rag_app` role with the caller's JWT claims, so Postgres row-level security drops chunks outside their access *before* ranking.

```mermaid
flowchart LR
    subgraph Answering["Answering: POST /api/ask"]
        Q2[Question + JWT] --> IG{Input guard<br/>injection phrases}
        IG -- suspicious --> B[400 + audit 'ask-blocked']
        IG -- ok --> H[Hybrid search + rerank<br/>top 5, RLS applied]
        H --> G{Top rerank score<br/>≥ min-score?}
        G -- no --> NF[Not found<br/>no LLM call<br/>audit 'ask-no-llm']
        G -- yes --> LLM["ChatClient<br/>numbered context [1]..[n]"]
        LLM --> OG{Output guard<br/>valid citations?}
        OG -- no --> NF2[Not found]
        OG -- yes --> A[Answer + cited chunks only<br/>audit 'ask']
    end
```

---

## How retrieval works

| Stage | What it does | Why |
|---|---|---|
| **Vector search** | Embeds the question with `nomic-embed-text` and takes the 20 nearest chunks by cosine distance (HNSW index). | Finds meaning: *"vacation allowance"* matches "paid time off". |
| **Keyword search** | `websearch_to_tsquery('english', q)` against a stored, generated `tsvector` column with a GIN index, ranked by `ts_rank_cd`. | Finds exact terms that embeddings blur: product names, codes, made-up words like "PeopleHub". |
| **Reciprocal Rank Fusion** | Each list gives a chunk `1 / (60 + rank)`; scores are summed. A chunk missing from a list gets 0 from it. | Combines lists by **position**, so cosine and `ts_rank_cd` never need to be put on the same scale. Chunks found by both retrievers rise to the top. |
| **Cross-encoder rerank** | Sends the question and each of the top 10 fused chunks *together* to `BAAI/bge-reranker-base` (via TEI) and sorts by its relevance score. | RRF only knows positions. The cross-encoder reads question and chunk side by side and scores actual relevance. |

---

## Key design decisions

| Decision | Why |
|---|---|
| **Redact PII before chunking and embedding** | Once text is embedded, PII lives in vectors, logs and backups. Redacting at the entry point means nothing downstream ever sees it. `PiiRedactor` is an interface, so the regex implementation can be swapped for Presidio or Cloud DLP. |
| **Local embeddings and reranker (Ollama, TEI)** | These touch every document. Running them locally means raw documents never leave our infrastructure. The chat model is local too by default (`qwen2.5:3b` via Ollama); switching to a hosted model such as Claude is one property (`spring.ai.model.chat`), and it would only ever see a few permitted, redacted chunks per question. |
| **Hybrid retrieval instead of vectors only** | Vectors find meaning, keywords find exact terms. RRF merges them by rank, so their incompatible score scales never need normalising. |
| **Keyword index as a generated column** | `content_tsv` is `GENERATED ALWAYS AS (to_tsvector('english', content)) STORED`, so Postgres stems each chunk once at write time and keeps it in sync. Searches only stem the question. |
| **Two candidate sizes** | Each retriever returns 20 candidates (cheap DB queries), but only the fused top 10 go to the reranker (one model pass per chunk). This halved rerank latency on a laptop CPU, from about 4 s to about 2 s. |
| **Reranker is optional and fails open** | Selected by `rag.rerank.enabled`. If TEI is down or slower than the read timeout (5 s), search logs a warning and returns the RRF order. A broken reranker may lower quality, but it never makes search unavailable. |
| **Own schema plus plain SQL for search, not a framework vector store** | Access control will be enforced by Postgres row-level security on our own `chunks` table. A framework-managed store would own the schema and sit outside that policy. JPA handles writes and JdbcTemplate handles the search queries. |
| **Access control in the database (phase 5), not in Java** | A `WHERE department = ?` in application code is one forgotten filter away from a leak. RLS applies to every query, including ones written later. |
| **Separate `rag_app` role, switched per transaction** | Superusers and table owners bypass RLS. Searches run `SET LOCAL ROLE rag_app` plus `set_config('app.departments' / 'app.clearance', ..., true)` inside one transaction, so the values cannot leak to the next request on a pooled connection. The role is `NOLOGIN`: there is no extra password to manage. |
| **Default deny** | The policy reads settings with `current_setting(..., true)`, which is NULL when unset, so a request that sets nothing sees only public (clearance 0) chunks. |
| **`hnsw.iterative_scan = strict_order` under RLS** | HNSW collects `ef_search` (40) nearest candidates and RLS filters afterwards, so a user who can see little could silently get fewer than k results. Iterative scans keep walking the graph until k visible rows are found (capped by `hnsw.max_scan_tuples`). No extra cost when the first batch is enough. |
| **Retrieval audit log, fail closed** | `retrieval_audit` stores the user's `sub`, time, mode and the returned chunk ids, never the query text or content. It is written as the app user, outside the `rag_app` transaction, and `rag_app` has no rights on it. If the insert fails the request fails: no results without an audit record (unlike the reranker, which fails open). |
| **Access rule comes from the signed token, never the request** | `departments` and `clearance` are JWT claims. A `?clearance=3` parameter would let anyone read everything. |
| **HS256 locally, RS256 later** | One shared secret is fine while the same party signs and verifies. With a real identity provider (Keycloak), the app verifies with a public key and can never mint tokens itself; only the `JwtDecoder` bean changes. The algorithm is pinned to avoid JWT "alg confusion" attacks. |
| **LLM sees only chunks RLS already allowed** | `/api/ask` reuses the same RLS-filtered hybrid search. Even a successful prompt injection can only misuse text the user was allowed to read; it can never reach another department's chunks. |
| **Retrieval gate before the LLM** | If the best rerank score is below `rag.ask.min-score`, the API answers "not found" without calling the model: faster, free, and nothing to hallucinate from. The threshold (−4.5) was chosen from measured scores, not guessed (see [results](#grounded-answers-phase-6)). If the reranker fails open, scores are RRF-sized, the gate never fires, and the prompt-based refusal takes over: it degrades, it never blocks good answers. |
| **Numbered context, cited chunks only** | Chunks go to the model as `[1]..[n]`; the response returns only the chunks the answer actually cites, so every claim can be checked against its source. |
| **Output guard fails closed** | An answer is accepted only if it is the exact "not found" sentence or cites at least one valid `[n]`. An uncited claim or a citation like `[7]` when 4 chunks were sent becomes "not found". A refusal is better than an unsupported answer. |
| **Input guard is a tripwire, not the boundary** | A regex check for obvious injection phrases ("ignore previous instructions", "system prompt") runs before any retrieval, returns `400` and leaves an `ask-blocked` audit row. Rephrasing gets past regexes, which is fine: RLS is the security boundary. `InputGuard` is an interface so a classifier (e.g. Llama Guard) can replace it. |
| **Audit what the LLM saw** | `/api/ask` audits every retrieved chunk, not just the cited ones, with modes `ask` (sent to the model), `ask-no-llm` (gate answered) and `ask-blocked`. Only `ask` rows mean data reached a model. |
| **Vendor-neutral tracing (OpenTelemetry)** | The app exports OTLP; locally to Jaeger, on GCP to Cloud Trace via a collector sidecar, optionally also to Langfuse. Spring AI's prompt/completion logging stays off, so traces hold timings and token counts, not document text. |
| **Schema changes as Flyway migrations, expand → backfill → contract** | Example: the embedding column was added nullable (V3), every chunk was re-embedded, then `SET NOT NULL` (V4). |
| **Structured JSON logs with ids, counts and timings, never content** | Logs are the most common accidental PII leak. Search and rerank logs record sizes and durations, never the query or chunk text. |
| **Reading rights and admin rights are separate** | Clearance decides what a user may *read*; uploading (which sets department and clearance tags that drive RLS for everyone) needs the separate `documents:write` scope. Even the CEO persona cannot upload. |
| **Rate limit after authentication** | The filter runs after JWT verification so it can key on the user, and before the controller so rejected requests never reach the database or the LLM. |
| **Prefixes and models in config, not code** | nomic's `search_document:` / `search_query:` prefixes are model-specific, so they live in `rag.embedding.*` and are empty for Gemini. Switching models is a profile, not a code change. |

### Known trade-offs

| Trade-off | Why it is acceptable here, and the upgrade path |
|---|---|
| **HS256 shared secret + persona login** | Fine for a public demo where the same app signs and verifies. Production: an identity provider (Entra ID, Okta, Keycloak) signs RS256 tokens, the app only verifies via `issuer-uri` / JWKS, and the demo login is switched off. RLS and the audit log stay unchanged. |
| **No reranker on GCP** | A CPU cross-encoder on Cloud Run would add seconds per question. Without it, retrieval is RRF order (recall@5 1.00, MRR 0.889 vs 0.907 with rerank, from the eval). The `Reranker` interface makes Vertex AI Ranking a drop-in. |
| **The "not found" gate is tuned to reranker scores** | With the reranker off, RRF scores (~0.03) never fall below −4.5, so every question reaches Gemini and the prompt + output guard do the refusing. Fix: a mode-aware gate (vector distance when rerank is off). |
| **More access can mean a shorter answer** | k is fixed at 5, so a manager's extra (less relevant) documents can push a useful chunk out of the context. A reranker or relevance cut-off fixes ordering; access control is not the problem. |
| **Rate limits are per instance** | Buckets live in memory, so with 2 instances a user could get up to 2× the limit. Production: Redis-backed buckets or an API gateway. |
| **Section-level clearance** | `company-handbook-mixed.pdf` declares per-section levels in the manifest, but the whole file is stored at its highest level (3). Safe by default; finer-grained ingestion is on the roadmap. |

---

## Tech stack

- **Java 21**, **Spring Boot 4.2** (MVC), **Spring AI 2.1**
- **PostgreSQL 16 + pgvector**: `vector(768)` with an HNSW index (cosine), plus a generated `tsvector` column with a GIN index
- **Ollama** with `nomic-embed-text` (768-dim embeddings) and `qwen2.5:3b` (local chat model); **Gemini** (`gemini-3.5-flash-lite`, `gemini-embedding-001`) on GCP, switched by Spring profile
- **Hugging Face Text Embeddings Inference (TEI)** with `BAAI/bge-reranker-base` (optional cross-encoder)
- **Flyway** migrations, **Hibernate** with `hibernate-vector`, Spring `RestClient`
- **Docker Compose**, started automatically by `spring-boot-docker-compose`; **Testcontainers** for tests
- ECS-format **structured JSON logging**; **OpenTelemetry** tracing (Micrometer bridge, OTLP) viewed in **Jaeger**
- **Bucket4j** + **Caffeine** for rate limiting
- **GCP:** Cloud Run, Cloud SQL (Postgres 16 + pgvector), Artifact Registry, Secret Manager, Cloud Logging, Workload Identity Federation
- **Terraform** (GCS remote state) and **GitHub Actions** (CI, Terraform plan/apply, canary deploy)

---

## Quick start

**Prerequisites:** Java 21+, Docker Desktop.

```bash
git clone https://github.com/karthik1193/secure-hybrid-rag.git
cd secure-hybrid-rag

# Start Postgres + Ollama and pull the embedding model (first time only)
docker compose up -d
docker compose exec ollama ollama pull nomic-embed-text
docker compose exec ollama ollama pull qwen2.5:3b      # local chat model for /api/ask

# Create a local JWT signing secret (git-ignored; the app reads it via spring.config.import)
printf 'RAG_JWT_SECRET=%s\n' "$(openssl rand -base64 48)" > .env

# Run the app (Flyway applies all migrations on startup)
./mvnw spring-boot:run
```

**Get a dev token.** [`scripts/mint_token.py`](scripts/mint_token.py) plays the identity provider locally and signs a token with the same secret:

```bash
python3 -m venv .venv && source .venv/bin/activate && pip install -r eval/requirements.txt
set -a; source .env; set +a
TOKEN=$(python scripts/mint_token.py --sub alice --departments hr --clearance 1)
ADMIN=$(python scripts/mint_token.py --sub admin --scope documents:write)   # uploads need this scope
```

Or open **http://localhost:8080/** and use the demo page (persona login, no script needed).

**Ingest a document** (or all of them: `RAG_TOKEN=$ADMIN python scripts/ingest_samples.py`). Every sample is fictional; [`samples/manifest.yaml`](samples/manifest.yaml) lists each file's department and clearance level.

```bash
curl -H "Authorization: Bearer $ADMIN" -F file=@samples/hr-leave-policy.pdf \
     -F title="HR Leave Policy" -F department=hr -F clearanceLevel=1 \
     http://localhost:8080/api/documents
```

**Search:**

```bash
# mode = vector (default) | keyword | hybrid
curl -H "Authorization: Bearer $TOKEN" "http://localhost:8080/api/search?q=vacation%20allowance&k=3&mode=hybrid"
```

### Optional: cross-encoder reranker

The reranker runs in its own container behind a Compose profile, so it never starts unless asked:

```bash
docker compose --profile rerank up -d reranker   # first start downloads the model (~1 GB)
```

Then enable it in `application.yaml`:

```yaml
rag:
  rerank:
    enabled: true              # false = keep RRF order
    base-url: http://localhost:8081
    connect-timeout: 2s
    read-timeout: 5s
```

With `enabled: true`, `mode=hybrid` reranks the fused top 10. If the container is stopped, search still works and logs one warning.

**Ask a question:**

```bash
curl -X POST http://localhost:8080/api/ask -H "Authorization: Bearer $TOKEN" \
     -H "Content-Type: application/json" -d '{"question":"How many PTO days do I get?"}'
```

> Docker Desktop needs about **8 GB** of memory for Postgres, Ollama (embeddings + chat) and the reranker together. With ~4 GB the reranker container gets OOM-killed (exit 137) and search silently falls back to RRF order.

### Optional: tracing with Jaeger

```bash
docker compose --profile tracing up -d jaeger    # UI on http://localhost:16686, OTLP on :4318
```

The app exports every request as an OpenTelemetry trace (HTTP, security, embedding, each SQL statement including the RLS setup, the reranker call, the chat call with token counts). Pick service `secure-hybrid-rag` in the Jaeger UI.

---

## API

| Method | Path | Description |
|---|---|---|
| `POST` | `/api/documents` | Multipart upload: `file` (PDF), `title`, `department`, `clearanceLevel` (0–3). Returns `201` with the document id and chunk count. Returns `422` if the PDF has no extractable text. |
| `GET` | `/api/search` | `q` (required, max 1000 chars), `k` (1–20, default 5), `mode` (`vector` \| `keyword` \| `hybrid`, default `vector`), `rerank` (hybrid only, default `true`; `false` returns the plain RRF order). Unknown modes return `400`. |
| `POST` | `/api/ask` | JSON `{"question": "..."}` (max 1000 chars). Returns `{"answer", "citations": [{"n", "chunkId", "title", "chunkIndex"}]}` with only the cited chunks. Answers "I can't find that in the documents you have access to." when retrieval is weak or the answer is not grounded. Returns `400` for blank questions or obvious prompt-injection attempts. |
| `GET` | `/actuator/health` | Health check (database details locally, status only on GCP). No token needed. |
| `GET` | `/api/demo/personas` | Demo personas with description, departments and clearance. No token needed. |
| `POST` | `/api/demo/login` | JSON `{"persona": "alice"}`. Returns `{"token", "expiresInSeconds": 900}`; `400` for unknown personas. Only when `rag.demo.enabled=true`. |
| `GET` | `/` | The demo page (static `index.html`). |

All other `/api/**` endpoints require `Authorization: Bearer <JWT>`; without a valid token they return `401` with the reason in the `WWW-Authenticate` header. Token claims: `sub`, `departments` (list, e.g. `["hr"]`), `clearance` (0–3), `exp`, and optionally `scope` (`documents:write` for uploads; `403` without it). `/api/ask` and the demo login return `429` with `Retry-After` when rate limited.

Clearance levels: `0` public, `1` employee, `2` manager, `3` executive.

> The `similarity` field in search results holds a different kind of score per mode: cosine similarity (vector), `ts_rank_cd` (keyword), RRF score (hybrid), or the cross-encoder logit (hybrid with reranking). Compare scores only within one response.

---

## Results so far

### Semantic search finds meaning, not words

`q = "vacation allowance"`, `mode = vector`:

| # | Document | Chunk excerpt | Similarity |
|---|---|---|---|
| 1 | HR Leave Policy | "All full-time employees receive 22 days of **paid time off** per year…" | 0.618 |
| 2 | HR Leave Policy | "Sick leave is separate from paid time off…" | 0.604 |
| 3 | Finance Salary Bands 2026 | "The 2026 merit budget is 3.5 percent of payroll…" | 0.554 |

The top hit never contains the word "vacation". Keyword search returns nothing for this query, and hybrid search returns the same three chunks as vector search, because a list that finds nothing contributes nothing to RRF.

### Hybrid search fixes what vectors miss

`q = "PeopleHub portal"`. "PeopleHub" is a made-up product name the embedding model has never seen:

| Mode | #1 result | Why |
|---|---|---|
| vector | Hr Employee Records, chunk 0 | Matches the general "HR" meaning, not the product |
| keyword | HR Leave Policy, chunk 1 | The only chunk that literally contains "PeopleHub" |
| **hybrid** | **HR Leave Policy, chunk 1** (RRF 0.0325 = 1/62 + 1/61) | Vector #2 plus keyword #1 beats any single-list #1 |

### Reranking separates relevant from irrelevant

The same query with the cross-encoder enabled:

| # | Chunk | Rerank score |
|---|---|---|
| 1 | HR Leave Policy, chunk 1 | **+1.05** |
| 2 | Hr Employee Records, chunk 1 | −7.76 |
| 3 | Engineering Incident Runbook, chunk 1 | −8.50 |

RRF scores for #1 and #2 differ by about 0.016. The cross-encoder puts one clearly relevant chunk at a positive score and everything else far below zero. That gap is what will let phase 6 answer "not found in your documents" instead of guessing. Measured latency on a laptop CPU: about 2 s for 10 candidates once warm.

### Retrieval evaluation (phase 4b)

[`eval/questions.yaml`](eval/questions.yaml) holds 18 labelled questions: 6 **paraphrase** (few shared words, e.g. "How much vacation do I get each year?"), 6 **exact** (codes and terms such as `BG-ALPHA`) and 6 **mixed**. Each question is labelled with a text snippet from the chunk that answers it, so labels survive re-ingestion and chunk size changes. [`eval/evaluate.py`](eval/evaluate.py) asks every question in four modes and reports recall@5 and MRR, overall and per question type.

```bash
# app running on :8080, reranker up (--profile rerank) and rag.rerank.enabled=true
# /api/search needs a JWT: evaluate as a user who can see every department
export RAG_TOKEN=$(python ../scripts/mint_token.py --sub eval --departments hr,finance,engineering,qa --clearance 3 --ttl 7200)
cd eval
python3 -m venv .venv && source .venv/bin/activate
pip install -r requirements.txt
python evaluate.py --show-misses      # writes eval/results/latest.md
```

| Mode | Recall@5 | MRR | MRR paraphrase | MRR exact | MRR mixed | Median latency |
|---|---|---|---|---|---|---|
| vector | 1.00 | 0.824 | 0.833 | 0.722 | 0.917 | 56 ms |
| keyword | 0.39 | 0.389 | 0.000 | 0.833 | 0.333 | 2 ms |
| hybrid (RRF) | 1.00 | 0.889 | 0.833 | 0.917 | 0.917 | 49 ms |
| hybrid + rerank | 0.94 | **0.907** | 0.722 | **1.000** | **1.000** | 1830 ms |

Measured 2026-12-07 on a MacBook Air (CPU only), k=5. Full per-question ranks: [`eval/results/latest.md`](eval/results/latest.md). Re-run on 2026-12-12 after phase 5 (RLS, iterative scan, audit log) with a full-access token: identical ranks and scores, vector median 54 ms. Access control added no measurable cost.

What the numbers show:

- **Keyword search alone fails on natural questions.** `websearch_to_tsquery` ANDs every word, so "How much vacation do I get each year?" matches nothing. It found 0 of 6 paraphrase questions, but ranked 5 of 6 exact-term questions first.
- **Vector search finds everything but ranks exact terms lower.** `inc-date-shortname` came 3rd and `PeopleHub portal` 2nd, because an embedding has no idea that a code name must match exactly.
- **RRF takes the best of both.** Recall stays at 1.00 and exact-term MRR rises from 0.72 to 0.92, with no extra latency: both searches together take about 50 ms.
- **The reranker gives the best ordering but costs 1.8 s and one miss.** Exact and mixed questions all rank 1st. But it dropped "What happens to someone who keeps getting poor reviews?" out of the top 5, because the cross-encoder did not link "poor reviews" to "rated 1 or 2 ... performance improvement plan". Reranking is a trade-off to measure, not a free win.

The script warns when the "hybrid + rerank" scores all fall in RRF's range, which means the reranker failed open and the row is not a real rerank result.

### Why access control matters

In the first table, result #3 is a **manager-only (clearance 2) salary chunk returned to an anonymous caller**, just because the question was vaguely related. The PeopleHub results also include clearance 2 and 3 chunks. This is the core risk of enterprise RAG: retrieval is good at finding things, including things the user should never see. Phase 5 closes this gap at the database layer, and phase 7 adds automated leak tests to prove it stays closed.

**Before: authenticated but not filtered.** A token for `alice` (`departments: ["hr"]`, `clearance: 1`) searching `leave` gets a valid `200`, but three of her five results are above her access:

| # | Chunk | Department | Clearance | Should alice see it? |
|---|---|---|---|---|
| 1 | HR Leave Policy, chunk 1 | hr | 1 | ✅ |
| 2 | HR Leave Policy, chunk 0 | hr | 1 | ✅ |
| 3 | Company Handbook (reorg + runway appendix) | hr | 3 | ❌ executive |
| 4 | HR Employee Records | hr | 2 | ❌ manager |
| 5 | Finance Acquisition Memo | finance | 3 | ❌ other department, executive |

Authentication alone proves *who* is asking, not *what* they may see. The policy below fixes this for every query:

```sql
CREATE POLICY chunk_access ON chunks FOR SELECT TO rag_app
USING (
    clearance_level = 0
    OR (department = ANY (string_to_array(current_setting('app.departments', true), ','))
        AND clearance_level <= NULLIF(current_setting('app.clearance', true), '')::smallint)
);
```

**After: the same search, now filtered by Postgres** (`q=leave`, `k=10`):

| User | Token claims | Results |
|---|---|---|
| alice | `hr`, clearance 1 | HR Leave Policy ×2, Q3 Earnings ×2 (public). All 4 chunks she is allowed to see, and nothing else. |
| ceo | `hr, finance, engineering, qa`, clearance 3 | 10 chunks across all four departments, including the acquisition memo and credential rotation |
| nobody | no departments | Q3 Earnings ×2 only (default deny: public chunks) |

How a request gets there: the controller turns the verified JWT into a `UserAccess(departments, clearance)`. `SearchService` runs each query inside a short transaction that first executes `SET LOCAL ROLE rag_app` and `set_config('app.departments' / 'app.clearance', ?, true)`. The search SQL itself has no access filter at all, which is the point. Embedding and reranking run outside the transaction, so no DB connection is held during model calls.

**Audit trail.** Each of those searches left a row in `retrieval_audit`:

| id | user_sub | mode | chunks returned |
|---|---|---|---|
| 1 | alice | vector | 4 |
| 2 | ceo | vector | 10 |
| 3 | ceo | hybrid | 10 |

So "who has been shown the acquisition memo?" is one query: join `retrieval_audit` to `chunks` on `c.id = ANY(chunk_ids)`.

### Grounded answers (phase 6)

**Same question, different answer by role.** `POST /api/ask` with `"What is the Project Juniper purchase price?"`:

| User | Answer | Citations |
|---|---|---|
| alice (`hr`, clearance 1) | "I can't find that in the documents you have access to." | none |
| ceo (all departments, clearance 3) | "The Project Juniper purchase price is $31 million. [1]" | Finance Acquisition Memo, chunk 0 |

The prompt never mentions access rules. alice's model call simply never received the acquisition memo, because RLS removed it during retrieval.

**Choosing the "not found" threshold from data.** Top rerank score for alice, per question:

| Question | Top chunk | Score |
|---|---|---|
| How many PTO days do I get? (answerable) | HR Leave Policy, chunk 0 | −3.51 |
| Project Juniper purchase price? (not visible to her) | Q3 Earnings, chunk 1 | −5.08 |

A first guess of −3.0 wrongly blocked the PTO question: cross-encoder scores rank well, but their absolute values are not probabilities. The threshold is now **−4.5**, closer to the irrelevant side, because wrongly blocking a real question costs more than one extra LLM call (the prompt and output guard still refuse). With only a 1.6-point gap the threshold is a latency/cost optimisation, not the hallucination defence. Next step: tune it on the eval set plus unanswerable questions.

With the gate, alice's Juniper question returns in about 2 s (retrieval + rerank only) instead of waiting for the model.

**Tracing found the real bottleneck.** One `/api/ask` trace on the laptop, as exported to Jaeger:

| Span | Time |
|---|---|
| JWT validation + authorization | ~80 ms |
| Embedding (Ollama) | 9.0 s |
| 2 × RLS transaction (`SET LOCAL ROLE`, `set_config`, search) | ~0.6 s |
| Chat `qwen2.5:3b` (Ollama) | 75.4 s |
| Audit insert | 0.2 s |

Retrieval and access control cost well under a second; the model calls dominated, and were far slower than in isolation (chat took 12 s in a standalone test). The cause was memory pressure in a ~4 GB Docker VM shared by Ollama, the reranker and Jaeger, the same pressure that OOM-killed the reranker. The trace also showed the reranker call was missing, because its `RestClient` was built manually; using Spring's injected `RestClient.Builder` made it traced.

### PII redaction

The fictional [`hr-employee-records.pdf`](samples/hr-employee-records.pdf) contains fake SSNs, emails and phone numbers. They are stored as `[REDACTED_SSN]`, `[REDACTED_EMAIL]` and `[REDACTED_PHONE]`. The sample also contains **known gaps on purpose**: names, a test card number and an SSN without dashes. That documents what a regex redactor cannot catch and why an NER-based redactor is the next step.

---

## Project layout

```
src/main/java/com/ai/secure_hybrid_rag/
├── controller/   HybridRagController (upload), SearchController (mode switch + validation), AskController
├── service/      IngestionService (read → redact → split → embed → save), SearchService (vector, keyword, hybrid; each query runs as rag_app with the caller's claims), AskService (guards, gate, ChatClient, citations), AuditService
├── ask/          AskRequest, AskResponse, Citation
├── search/       RetrievedChunk, RrfFusion, Reranker, TeiReranker, PassThroughReranker
├── config/       RerankConfig (TEI or pass-through), SecurityConfig (JWT resource server, HS256 decoder + encoder, upload scope)
├── demo/         DemoProperties (personas), DemoLoginController (persona → 15-minute token)
├── ratelimit/    RateLimitFilter (Bucket4j token buckets), RateLimitProperties
├── security/     UserAccess (JWT claims → departments + clearance)
├── guardrails/   PiiRedactor, RegexPiiRedactor, InputGuard, RegexInputGuard
└── ingestion/    JPA entities and repositories
src/main/resources/db/migration/   V1..V8 Flyway migrations (V5 = tsvector + GIN, V6 = rag_app role + RLS policy, V7 = retrieval_audit, V8 = SET ROLE grant for Cloud SQL)
src/main/resources/static/         Demo page (index.html)
terraform/                         bootstrap (state bucket) and envs/demo (all GCP resources)
.github/workflows/                 ci.yml (PR tests), deploy.yml (canary deploy), terraform.yml (plan / apply)
docs/                              TEARDOWN.md (costs, pause/resume, teardown), images/
samples/                           Fictional company documents + manifest
eval/                              Python retrieval eval: questions.yaml, evaluate.py, results/
scripts/                           Dev tools: mint_token.py (local JWTs, dev only), ingest_samples.py (upload the manifest)
```

---

## Testing

```bash
./mvnw test   # needs Docker: Testcontainers starts a throwaway pgvector Postgres
```

The integration tests run the whole app on a random port against a real Postgres with every Flyway migration (including the RLS policy). The embedding and chat models are replaced by fakes, so no Ollama or API key is needed, and the fake chat model records every prompt it receives. Before each test, [`rls-test-data.sql`](src/test/resources/rls-test-data.sql) loads 5 chunks. Each one has a unique marker word, so a test can name exactly which chunk leaked:

| Chunk | Department | Clearance |
|---|---|---|
| A | finance | 0 (public) |
| B | hr | 1 |
| C | hr | 2 |
| D | finance | 3 |
| E | engineering | 1 |

**Access matrix.** Each user must see *exactly* these chunks, no more and no fewer, in every search mode (vector, keyword, hybrid, hybrid + rerank) and in the prompt sent to the LLM by `/api/ask`:

| User (departments / clearance) | Sees |
|---|---|
| alice (hr / 1) | A, B |
| HR manager (hr / 2) | A, B, C |
| finance analyst (finance / 1) | A |
| engineer (engineering / 1) | A, E |
| CEO (all / 3) | A, B, C, D, E |
| no claims | A |

- `RlsLeakTest`: the matrix above × 4 search modes. Also checks that `rag_app` with no claims sees only public rows (default deny), that one user's claims never carry over to the next request on the same pooled connection, and that `rag_app` cannot read the audit table or update chunks.
- `SecurityTest`: health is open; no token, a malformed token, the wrong signing key, an expired token and `alg: none` all get 401. Out-of-range clearance (9) is clamped to public. Bad input returns 400, not 403. The audit row records the right user, mode and chunk ids. Upload without a token is 401, with a valid CEO token but no `documents:write` scope 403.
- `DemoLoginTest`: a demo token sees exactly its persona's chunks, the audit row says `demo-erin`, unknown personas and raw claims get 400, demo tokens cannot upload, the page and persona list are public.
- `RateLimitTest` (own context with tiny limits): the 4th ask in a minute gets 429 with `Retry-After`, other users are unaffected, no token is still 401, search is not limited, the 3rd login from one IP gets 429.
- `AskLeakTest`: the LLM prompt contains only the user's allowed chunks. Only cited chunks are returned. An uncited answer or an out-of-range citation such as `[9]` becomes "not found". A prompt-injection question gets 400, the model is never called, and the attempt is audited as `ask-blocked`.
- `PiiIngestionTest`: ingests the fictional HR records PDF end to end and checks that no SSN, email or phone number is stored in its original form.
- `RegexPiiRedactorTest`: each PII type, several phone formats, repeated matches, null/blank input, and normal text left untouched.
- `RrfFusionTest`: chunk found by both lists ranks first with the exact RRF score, empty-list cases, limits, and the fused score replacing the original.
- `EmbeddingExplorationTest`: 768-dim vectors, similar texts closer than unrelated ones (needs Ollama running).
- `PdfReaderExplorationTest`: PDF text extraction on the samples.

---

## Roadmap details

- **4b: Evaluation (done; next: OR-style keyword query, candidate pool and chunk size experiments).** A labelled question set (paraphrase, exact-term and mixed questions) with known relevant chunks. Compare recall@5 and MRR for vector, keyword, hybrid and hybrid + rerank, plus candidate pool size and chunk size.
- **5: Access control (done).** JWT resource server with a dev token script, V6 `rag_app` role + RLS policy, claims passed to Postgres per request, `hnsw.iterative_scan` so RLS never silently shortens results, and a V7 retrieval audit log. Next for this area: swap the HS256 dev setup for Keycloak (RS256) in the GCP demo.
- **6: Answers (done).** `POST /api/ask` with Spring AI `ChatClient` (local `qwen2.5:3b`, Claude switchable), numbered citations returning only cited chunks, a reranker-score gate for "not found", input and output guardrails, audit modes, and OpenTelemetry traces in Jaeger. Next for this area: export traces to Langfuse (tokens and cost per step), tag traces with outcome and user, tune the gate threshold on the eval set, and compare answer quality of qwen vs Claude Haiku with Ragas.
- **7: Integration tests (done).** Testcontainers tests with fake models: an access matrix of 6 users × 4 search modes plus the `/api/ask` prompt, default deny, no claim carry-over on pooled connections, JWT attack cases, guardrails, audit rows, and PII redaction end to end. Next for this area: a property-style test with random departments and clearances, and running the suite in CI.
- **8: CI (done).** GitHub Actions runs the full suite on every PR; `test` is a required check on `main`.
- **9: Live demo (done).** Terraform-managed GCP project, Workload Identity Federation, canary deploys with automatic rollback, Terraform plan/apply in CI, persona login, upload scope, rate limits, cost guards. Next for this area: Vertex AI Ranking as a `Reranker`, a mode-aware "not found" gate, token-usage metrics per user, and an identity provider (RS256) instead of the demo login.
- **Stretch:** document versioning and re-indexing, per-section clearance (see `company-handbook-mixed.pdf`), and Presidio for NER-based PII detection.

---

*All sample documents describe **Halden Systems**, a fictional company. No real personal or company data is used anywhere in this repository.*
