-- Stemmed full-text form of each chunk, computed by Postgres on insert/update.
-- Must use the same 'english' config as the search queries.
ALTER TABLE chunks ADD COLUMN content_tsv tsvector
    GENERATED ALWAYS AS (to_tsvector('english', content)) STORED;

CREATE INDEX idx_chunks_content_tsv ON chunks USING gin (content_tsv);
