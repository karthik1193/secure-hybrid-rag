## Phase 3: Embeddings, PII redaction and vector search

### What changed
- **Local embeddings**: Ollama (`ollama/ollama:0.40.19`) in `compose.yaml`, model `nomic-embed-text` (768 dims), via `spring-ai-starter-model-ollama`.
- **PII redaction before embedding**: `PiiRedactor` interface + `RegexPiiRedactor` (SSN, email, phone). Text is redacted before chunking, so PII never reaches chunks, vectors or logs. Sample `hr-employee-records.pdf` (fictional) documents the known gaps (names, card numbers, undashed SSNs).
- **Structured logging**: ECS JSON, one INFO line per ingest with ids, counts and timings, never content.
- **Schema**
  - `V3__embeddings.sql`: `embedding vector(768)` + HNSW index (`vector_cosine_ops`, m=16, ef_construction=64).
  - `V4__embedding_not_null.sql`: `SET NOT NULL` after a clean re-ingest (expand, backfill, contract).
- **Ingestion** embeds all chunks in one batch call with the `search_document: ` prefix, before any DB write.
- **Search**: `GET /api/search?q=&k=` embeds the query with `search_query: ` and ranks by `embedding <=> ?::vector` via JdbcTemplate. Validates `q` (non-blank, max 1000 chars) and `k` (1 to 20).

### Design decisions
- Plain SQL for search (not Spring AI `PgVectorStore`), so the schema stays ours and phase 5 row-level security applies to it.
- `ORDER BY` the raw `<=>` distance so the HNSW index can serve the query; similarity (`1 - distance`) is for display only.
- Query text is never logged, since users can paste PII into a search box.

### Verification
- `RegexPiiRedactorTest` and `EmbeddingExplorationTest` pass.
- 10 documents / 20 chunks re-ingested, all with embeddings.
- `q=vacation allowance` returns the leave-policy "paid time off" chunk first (similarity 0.62), with no keyword overlap.
- `EXPLAIN` with `enable_seqscan = off` shows `Index Scan using idx_chunks_embedding`.

### Known gap (next phases)
Search has no access filtering yet: an anonymous query returned a finance salary-band chunk (clearance 2). Phase 5 adds JWT roles mapped to Postgres row-level security.
