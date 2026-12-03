-- Keyword (full-text) search for hybrid retrieval.
-- Generated column: Postgres keeps it in sync with content on every insert/update,
-- so ingestion code does not change and the entity does not need a field for it.
ALTER TABLE chunks
    ADD COLUMN content_tsv tsvector
        GENERATED ALWAYS AS (to_tsvector('english', content)) STORED;

-- GIN is the inverted index for tsvector: word stem -> chunks containing it.
CREATE INDEX idx_chunks_content_tsv ON chunks USING gin (content_tsv);
