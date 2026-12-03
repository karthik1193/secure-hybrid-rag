# Secure Hybrid RAG

**Enterprise document search with hybrid retrieval, PII redaction and (in progress) role-based access control enforced in the database.**

Built with Java 21, Spring Boot 4, Spring AI, PostgreSQL + pgvector, and local models via Ollama.

Most RAG demos answer *"can the model find the right paragraph?"*. Enterprise RAG has to answer two harder questions as well:

1. **Who is allowed to see that paragraph?** An HR policy, a salary band and an acquisition memo all live in the same index.
2. **What must never be stored or sent anywhere?** SSNs, emails and phone numbers inside source documents.

This project is a production-shaped answer to both, built in phases with a write-up for each one in [`docs/phases/`](docs/phases).

---

## Status

| Phase | Scope | Status |
|---|---|---|
| 1 | Spring Boot skeleton, pgvector Postgres in Docker, Flyway | ✅ Done |
| 2 | PDF ingestion, token chunking, department + clearance metadata per chunk | ✅ Done |
| 3 | Local embeddings (nomic-embed-text), HNSW index, PII redaction, structured logs, vector search | ✅ Done |
| 4 | Keyword search (Postgres full-text), Reciprocal Rank Fusion, cross-encoder reranking | ✅ Implemented |
| 4b | Retrieval evaluation in Python: recall@k, MRR per search mode; Ragas answer quality | 📋 Planned |
| 5 | JWT roles mapped to **Postgres row-level security**, retrieval audit log | 📋 Planned |
| 6 | Grounded answers with citations (Spring AI `ChatClient` + Claude), guardrails, OpenTelemetry → Langfuse | 📋 Planned |
| 7 | Testcontainers integration tests, including access-leak tests | 📋 Planned |
| 9 | Live demo on GCP (Cloud Run, Cloud SQL), provisioned with Terraform | 📋 Planned |

> **Current limitation:** access filtering (phase 5) is not built yet, so every caller can retrieve every chunk. The [demo below](#why-access-control-matters) shows exactly why phase 5 exists.

---

## Architecture

```mermaid
flowchart LR
    subgraph Ingestion["Ingestion: POST /api/documents"]
        PDF[PDF + department + clearance] --> R[PDF reader<br/>per page]
        R --> PII[PII redaction<br/>SSN, email, phone]
        PII --> S[Token splitter<br/>500 tokens]
        S --> E1[Embed batch<br/>nomic-embed-text<br/>'search_document: ']
        E1 --> DB[(PostgreSQL<br/>pgvector HNSW<br/>+ tsvector GIN)]
    end

    subgraph Retrieval["Retrieval: GET /api/search"]
        Q[Question] --> E2[Embed<br/>'search_query: ']
        Q --> KW[Full-text query<br/>websearch_to_tsquery]
        E2 --> V[Vector top 20<br/>cosine via HNSW]
        KW --> K[Keyword top 20<br/>ts_rank_cd via GIN]
        V --> F[RRF fusion]
        K --> F
        F --> RR[Cross-encoder rerank<br/>bge-reranker, optional]
        RR --> OUT[Top k chunks<br/>with vectorRank / keywordRank]
    end

    DB --- V
    DB --- K
```

**Planned (phases 5 and 6):** the database connection carries the caller's roles, and Postgres row-level security drops chunks above their clearance *before* ranking. The top chunks then go to an LLM, which answers with citations.

---

## Key design decisions

| Decision | Why |
|---|---|
| **Redact PII before chunking and embedding** | Once text is embedded, PII lives in vectors, logs and backups. Redacting at the entry point means nothing downstream ever sees it. `PiiRedactor` is an interface, so the regex implementation can be swapped for Presidio or Cloud DLP. |
| **Local embeddings and reranker (Ollama, TEI)** | These touch every document. Running them locally means raw documents never leave our infrastructure. Only the LLM (phase 6) is hosted, and it sees just a few permitted, redacted chunks per question. |
| **Hybrid retrieval instead of vectors only** | Vectors find meaning (*"vacation allowance"* → "paid time off"). Keywords find exact terms (product names, codes) that embeddings blur. RRF merges the two by rank, so their incompatible score scales never need normalising. |
| **Reranker is optional and fails open** | A cross-encoder sharpens the final top k. If it is down or slow (5 s timeout), search returns the RRF order and logs a warning. A broken reranker may lower quality, but it never makes search unavailable. |
| **Own schema plus plain SQL for search, not a framework vector store** | Access control will be enforced by Postgres row-level security on our own `chunks` table. A framework-managed store would own the schema and sit outside that policy. JPA handles writes and JdbcTemplate handles the search queries. |
| **Access control in the database (phase 5), not in Java** | A `WHERE department = ?` in application code is one forgotten filter away from a leak. RLS applies to every query, including ones written later. |
| **Schema changes as Flyway migrations, expand → backfill → contract** | Example: the embedding column was added nullable (V3), every chunk was re-embedded, then `SET NOT NULL` (V4). |
| **Structured JSON logs with ids and counts, never content** | Logs are the most common accidental PII leak. Search logs record the query length, never the query text. |

---

## Tech stack

- **Java 21**, **Spring Boot 4.2** (MVC), **Spring AI 2.1**
- **PostgreSQL 16 + pgvector**: `vector(768)` with an HNSW index (cosine), plus a `tsvector` generated column with a GIN index
- **Ollama** with `nomic-embed-text` (768-dim embeddings), running locally in Docker
- **Hugging Face Text Embeddings Inference** with `BAAI/bge-reranker-base` (optional cross-encoder)
- **Flyway** migrations, **Hibernate** with `hibernate-vector`
- **Docker Compose**, started automatically by `spring-boot-docker-compose`; **Testcontainers** for tests
- ECS-format **structured JSON logging**

---

## Quick start

**Prerequisites:** Java 21+, Docker Desktop.

```bash
git clone https://github.com/karthik1193/secure-hybrid-rag.git
cd secure-hybrid-rag

# Start Postgres + Ollama and pull the embedding model (first time only)
docker compose up -d
docker compose exec ollama ollama pull nomic-embed-text

# Run the app (Flyway applies all migrations on startup)
./mvnw spring-boot:run
```

**Ingest a document.** Every sample is fictional; [`samples/manifest.yaml`](samples/manifest.yaml) lists each file's department and clearance level.

```bash
curl -F file=@samples/hr-leave-policy.pdf \
     -F title="HR Leave Policy" -F department=hr -F clearanceLevel=1 \
     http://localhost:8080/api/documents
```

**Search:**

```bash
# mode = hybrid (default) | vector | keyword
curl "http://localhost:8080/api/search?q=vacation%20allowance&k=3&mode=hybrid"
```

**Optional: turn on the cross-encoder reranker.** Set these in `application.yaml`:

```yaml
rag:
  rerank:
    enabled: true
spring:
  docker:
    compose:
      profiles:
        active: rerank
```

---

## API

| Method | Path | Description |
|---|---|---|
| `POST` | `/api/documents` | Multipart upload: `file` (PDF), `title`, `department` (`finance` \| `hr` \| `engineering` \| `qa`), `clearanceLevel` (0–3). Returns `201` with the document id and chunk count. Returns `422` if the PDF has no extractable text. |
| `GET` | `/api/search` | `q` (required, max 1000 chars), `k` (1–20, default 5), `mode` (`hybrid` \| `vector` \| `keyword`). Each hit includes `score`, `vectorRank` and `keywordRank`, so you can see why it ranked where it did. |
| `GET` | `/actuator/health` | Health check with database details. |

Clearance levels: `0` public, `1` employee, `2` manager, `3` executive.

---

## Results so far

### Semantic search finds meaning, not words

`q = "vacation allowance"`, `mode = vector`:

| # | Document | Chunk excerpt | Similarity |
|---|---|---|---|
| 1 | HR Leave Policy | "All full-time employees receive 22 days of **paid time off** per year…" | 0.618 |
| 2 | HR Leave Policy | "Sick leave is separate from paid time off…" | 0.604 |
| 3 | Finance Salary Bands 2026 | "The 2026 merit budget is 3.5 percent of payroll…" | 0.554 |

The top hit never contains the word "vacation". Keyword search alone returns nothing for this query, which is the main reason to run both.

### Why access control matters

Look at result #3 above: a **manager-only (clearance 2) salary chunk returned to an anonymous caller**, just because the question was vaguely related. This is the core risk of enterprise RAG. Retrieval is good at finding things, including things the user should never see. Phase 5 closes this gap at the database layer, and phase 7 adds automated leak tests to prove it stays closed.

### PII redaction

The fictional [`hr-employee-records.pdf`](samples/hr-employee-records.pdf) contains fake SSNs, emails and phone numbers. They are stored as `[REDACTED_SSN]`, `[REDACTED_EMAIL]` and `[REDACTED_PHONE]`. The sample also contains **known gaps on purpose**: names, a test card number and an SSN without dashes. That documents what a regex redactor cannot catch and why an NER-based redactor is the next step.

---

## Project layout

```
src/main/java/com/ai/secure_hybrid_rag/
├── controller/   HybridRagController (upload), SearchController
├── service/      IngestionService: read → redact → split → embed → save
├── search/       SearchService, RrfFusion, Reranker (TEI / pass-through)
├── guardrails/   PiiRedactor, RegexPiiRedactor
└── ingestion/    JPA entities and repositories
src/main/resources/db/migration/   V1..V5 Flyway migrations
samples/                           Fictional company documents + manifest
docs/phases/                       Design write-up per phase
```

---

## Testing

```bash
./mvnw test
```

- `RegexPiiRedactorTest`: each PII type, four phone formats, repeated matches, null/blank input, and normal text left untouched.
- `RrfFusionTest`: fusion maths, rank bookkeeping, limits, empty inputs.
- `TeiRerankerTest`: reorders by cross-encoder score and falls back to RRF order on errors (mocked HTTP).
- `EmbeddingExplorationTest`: 768-dim vectors, similar texts closer than unrelated ones (needs Ollama running).

---

## Roadmap details

- **4b: Evaluation.** A labelled question set with known relevant chunks. Compare recall@5 and MRR for vector, keyword, hybrid and hybrid + rerank, and tune `hnsw.ef_search`. Add Ragas faithfulness and answer relevance once answers exist.
- **5: Access control.** JWT (Keycloak) roles mapped to department and clearance. Per-request Postgres session settings plus **row-level security policies** on `chunks`. An audit log of which chunk ids each user retrieved.
- **6: Answers.** `POST /api/ask` sends the retrieved chunks to Claude via Spring AI `ChatClient` and returns the answer with chunk citations. It adds prompt-injection and output-PII guardrails as advisors, and OpenTelemetry traces into Langfuse (latency, tokens, cost per step).
- **7: Integration tests** with Testcontainers, including "an HR employee can never retrieve finance clearance-2 chunks" for every search mode.
- **9: Live demo** on GCP: Cloud Run, Cloud SQL with pgvector, Artifact Registry, Secret Manager, all in Terraform, with demo users per role and a budget alert.
- **Stretch:** document versioning and re-indexing, per-section clearance (see `company-handbook-mixed.pdf`), and Presidio for NER-based PII detection.

---

*All sample documents describe **Halden Systems**, a fictional company. No real personal or company data is used anywhere in this repository.*
