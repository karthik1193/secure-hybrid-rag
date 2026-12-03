package com.ai.secure_hybrid_rag.search;

import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.StringJoiner;
import java.util.UUID;

@Slf4j
@Service
public class SearchService {

    // nomic-embed-text task prefix for queries; chunks were embedded with "search_document: ".
    private static final String QUERY_PREFIX = "search_query: ";

    // <=> is cosine distance and matches the HNSW index (vector_cosine_ops).
    // ORDER BY the raw distance so the index can be used; similarity is only for display.
    private static final String SEARCH_SQL = """
            SELECT c.id, d.title, c.chunk_index, c.content, c.department, c.clearance_level,
                   1 - (c.embedding <=> ?::vector) AS similarity
            FROM chunks c
            JOIN documents d ON d.id = c.document_id
            ORDER BY c.embedding <=> ?::vector
            LIMIT ?
            """;

    private final EmbeddingModel embeddingModel;
    private final JdbcTemplate jdbcTemplate;

    public SearchService(EmbeddingModel embeddingModel, JdbcTemplate jdbcTemplate) {
        this.embeddingModel = embeddingModel;
        this.jdbcTemplate = jdbcTemplate;
    }

    public List<SearchHit> search(String query, int k) {
        long start = System.nanoTime();

        float[] queryVector = embeddingModel.embed(QUERY_PREFIX + query);
        String vec = toPgVector(queryVector);

        // Each ? gets its own value, so the vector is passed twice.
        List<SearchHit> hits = jdbcTemplate.query(SEARCH_SQL, (rs, rowNum) -> new SearchHit(
                rs.getObject("id", UUID.class),
                rs.getString("title"),
                rs.getInt("chunk_index"),
                rs.getString("content"),
                rs.getString("department"),
                rs.getShort("clearance_level"),
                rs.getDouble("similarity")
        ), vec, vec, k);

        long durationMs = (System.nanoTime() - start) / 1_000_000;
        // Never log the query text: users can paste PII into a search box.
        log.info("Search queryLength={} k={} hits={} durationMs={}", query.length(), k, hits.size(), durationMs);
        return hits;
    }

    /** Formats a vector as pgvector's text literal, e.g. [0.12,-0.03,...]. */
    private static String toPgVector(float[] v) {
        StringJoiner sj = new StringJoiner(",", "[", "]");
        for (float f : v) {
            sj.add(Float.toString(f));
        }
        return sj.toString();
    }
}
