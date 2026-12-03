package com.ai.secure_hybrid_rag.search;

import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.StringJoiner;
import java.util.UUID;

@Slf4j
@Service
public class SearchService {

    // nomic-embed-text task prefix for queries; chunks were embedded with "search_document: ".
    private static final String QUERY_PREFIX = "search_query: ";

    // Each list contributes this many candidates to RRF. Deeper lists let a chunk that is
    // only mid-ranked in both still win; 20 is plenty for a small corpus.
    private static final int HYBRID_CANDIDATES = 20;

    // <=> is cosine distance and matches the HNSW index (vector_cosine_ops).
    // ORDER BY the raw distance so the index can be used; similarity is only for display.
    private static final String VECTOR_SQL = """
            SELECT c.id, d.title, c.chunk_index, c.content, c.department, c.clearance_level,
                   1 - (c.embedding <=> ?::vector) AS score
            FROM chunks c
            JOIN documents d ON d.id = c.document_id
            ORDER BY c.embedding <=> ?::vector
            LIMIT ?
            """;

    // websearch_to_tsquery accepts user-style input ("quoted phrase", or, -exclude) and never
    // throws on odd punctuation, unlike to_tsquery. @@ uses the GIN index on content_tsv.
    private static final String KEYWORD_SQL = """
            SELECT c.id, d.title, c.chunk_index, c.content, c.department, c.clearance_level,
                   ts_rank_cd(c.content_tsv, q) AS score
            FROM chunks c
            JOIN documents d ON d.id = c.document_id,
                 websearch_to_tsquery('english', ?) AS q
            WHERE c.content_tsv @@ q
            ORDER BY score DESC
            LIMIT ?
            """;

    private static final RowMapper<SearchHit> VECTOR_ROW = (rs, rowNum) -> new SearchHit(
            rs.getObject("id", UUID.class),
            rs.getString("title"),
            rs.getInt("chunk_index"),
            rs.getString("content"),
            rs.getString("department"),
            rs.getShort("clearance_level"),
            rs.getDouble("score"),
            rowNum + 1,
            null);

    private static final RowMapper<SearchHit> KEYWORD_ROW = (rs, rowNum) -> new SearchHit(
            rs.getObject("id", UUID.class),
            rs.getString("title"),
            rs.getInt("chunk_index"),
            rs.getString("content"),
            rs.getString("department"),
            rs.getShort("clearance_level"),
            rs.getDouble("score"),
            null,
            rowNum + 1);

    private final EmbeddingModel embeddingModel;
    private final JdbcTemplate jdbcTemplate;
    private final Reranker reranker;

    public SearchService(EmbeddingModel embeddingModel, JdbcTemplate jdbcTemplate, Reranker reranker) {
        this.embeddingModel = embeddingModel;
        this.jdbcTemplate = jdbcTemplate;
        this.reranker = reranker;
    }

    public List<SearchHit> search(String query, int k, SearchMode mode) {
        long start = System.nanoTime();

        List<SearchHit> hits = switch (mode) {
            case VECTOR -> vectorSearch(query, k);
            case KEYWORD -> keywordSearch(query, k);
            case HYBRID -> {
                int depth = Math.max(k, HYBRID_CANDIDATES);
                // Fuse to a shortlist, then let the reranker pick the final k from it.
                List<SearchHit> shortlist = RrfFusion.fuse(vectorSearch(query, depth),
                        keywordSearch(query, depth), RrfFusion.DEFAULT_K, depth);
                yield reranker.rerank(query, shortlist, k);
            }
        };

        long durationMs = (System.nanoTime() - start) / 1_000_000;
        // Never log the query text: users can paste PII into a search box.
        log.info("Search mode={} queryLength={} k={} hits={} durationMs={}",
                mode, query.length(), k, hits.size(), durationMs);
        return hits;
    }

    List<SearchHit> vectorSearch(String query, int limit) {
        String vec = toPgVector(embeddingModel.embed(QUERY_PREFIX + query));
        // Each ? gets its own value, so the vector is passed twice.
        return jdbcTemplate.query(VECTOR_SQL, VECTOR_ROW, vec, vec, limit);
    }

    List<SearchHit> keywordSearch(String query, int limit) {
        return jdbcTemplate.query(KEYWORD_SQL, KEYWORD_ROW, query, limit);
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
