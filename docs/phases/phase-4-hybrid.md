## Phase 4: Hybrid search (keyword + vector + RRF) and reranking

### What changed
- **`V5__fulltext.sql`**: `content_tsv tsvector GENERATED ALWAYS AS (to_tsvector('english', content)) STORED` + GIN index. Postgres keeps it in sync, so ingestion code is unchanged.
- **Keyword search**: `websearch_to_tsquery` + `@@` + `ts_rank_cd`. Accepts user-style input (quoted phrases, `-exclude`) and never errors on punctuation.
- **RRF fusion** (`RrfFusion`): `score = sum of 1 / (60 + rank)` over the vector and keyword top-20 lists. It uses ranks only, so cosine similarity and ts_rank (different scales) need no normalising.
- **Reranking** (`Reranker` interface):
  - `TeiReranker` calls a local cross-encoder (`BAAI/bge-reranker-base` on Hugging Face Text Embeddings Inference) to reorder the fused shortlist.
  - It fails open to the RRF order if the reranker is down or slow (5 s timeout).
  - Off by default (`rag.rerank.enabled`); `PassThroughReranker` keeps the RRF order.
- **API**: `GET /api/search?q=&k=&mode=vector|keyword|hybrid` (default `hybrid`). Each hit carries `vectorRank` and `keywordRank`, so you can see why it ranked where it did.

### Why hybrid
| Query | Vector | Keyword | Hybrid |
|---|---|---|---|
| `vacation allowance` (no word overlap with "paid time off") | finds it | nothing | finds it |
| `PeopleHub portal` (exact product name) | fuzzy | exact hit | exact hit first |

### Design decisions
- Local reranker, like local embeddings: chunk text never leaves our infrastructure.
- The reranker is an interface plus a config switch, so a hosted API (Cohere, Voyage) is a one-class change.
- Fail open on reranking but not on retrieval: a slow reranker degrades quality, never availability.

### Verification
- Unit tests: `RrfFusionTest` (4), `TeiRerankerTest` (3, MockRestServiceServer: reorder + fail-open), `RegexPiiRedactorTest` (8).
- Manual: compare `mode=vector|keyword|hybrid` for the two queries above.

### Still open
No access filtering yet: every caller sees every chunk. Phase 5 adds JWT roles mapped to Postgres row-level security.
