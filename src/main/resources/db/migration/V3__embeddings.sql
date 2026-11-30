-- 768 = nomic-embed-text output size. Nullable until existing rows are re-embedded;
-- V4 adds NOT NULL.x
ALTER TABLE chunks ADD COLUMN embedding vector(768);


CREATE INDEX idx_chunks_embedding ON chunks USING hnsw (embedding vector_cosine_ops)
    WITH (m = 16, ef_construction = 64);
