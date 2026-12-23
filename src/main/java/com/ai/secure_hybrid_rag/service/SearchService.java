package com.ai.secure_hybrid_rag.service;

import com.ai.secure_hybrid_rag.search.Reranker;
import com.ai.secure_hybrid_rag.search.RetrievedChunk;
import com.ai.secure_hybrid_rag.search.RrfFusion;
import com.ai.secure_hybrid_rag.security.UserAccess;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.StringJoiner;
import java.util.UUID;
import java.util.function.Supplier;

@Service
public class SearchService {

    private final EmbeddingModel embeddingModel;
    private final JdbcTemplate jdbcTemplate;
    private static final int CANDIDATES = 20;
    private static final int RERANK_CANDIDATES = 10;
    private final Reranker reranker;
    private final TransactionTemplate tx;
    private final ObservationRegistry observationRegistry;
    // Model-specific: nomic wants "search_query: ", Gemini wants nothing. Set per profile.
    private final String queryPrefix;

    public SearchService(EmbeddingModel embeddingModel, JdbcTemplate jdbcTemplate,
                         Reranker reranker, TransactionTemplate tx, ObservationRegistry observationRegistry,
                         @Value("${rag.embedding.query-prefix:}") String queryPrefix) {
        this.embeddingModel =  embeddingModel;
        this.queryPrefix = queryPrefix;
        this.jdbcTemplate = jdbcTemplate;
        this.reranker = reranker;
        this.tx = tx;
        this.observationRegistry = observationRegistry;
    }

    public List<RetrievedChunk> search(String query, int k, UserAccess user) {
        float[] queryVector = embeddingModel.embed(queryPrefix + query);
        String vec = toPgVector(queryVector);

        String sql = """
        SELECT c.id, d.title, c.chunk_index, c.content, c.department, c.clearance_level,
               1- (c.embedding <=> ?::vector) AS similarity
        FROM chunks c
        JOIN documents d ON d.id = c.document_id
        ORDER BY c.embedding <=>?::vector
        LIMIT ?
        """;

        return withAccess(user, () ->jdbcTemplate.query(sql, (rs, rowNum) -> new RetrievedChunk(
                rs.getObject("id", UUID.class),
                rs.getString("title"),
                rs.getInt("chunk_index"),            // chunk_index
                rs.getString("content"),            // content
                rs.getString("department"),            // department
                rs.getShort("clearance_level"),            // clearance_level → short
                rs.getDouble("similarity")             // similarity → double
        ), vec, vec, k));    // one value per ?, in order
    }

    public List<RetrievedChunk> keywordSearch(String query, int k, UserAccess user) {

        String sql = """
           SELECT c.id, d.title, c.chunk_index, c.content, c.department, c.clearance_level,
                       ts_rank_cd(c.content_tsv, q) AS score
                FROM chunks c
                JOIN documents d ON d.id = c.document_id,
                     websearch_to_tsquery('english', ?) AS q
                WHERE c.content_tsv @@ q
                ORDER BY score DESC
                LIMIT ?
           """;
        return withAccess(user, () -> jdbcTemplate.query(sql, (rs, rowNum) -> new RetrievedChunk(
                rs.getObject("id", UUID.class),
                rs.getString("title"),
                rs.getInt("chunk_index"),
                rs.getString("content"),
                rs.getString("department"),
                rs.getShort("clearance_level"),
                rs.getDouble("score")
        ), query, k));
    }

    public List<RetrievedChunk> hybridSearch(String query, int k, boolean rerank, UserAccess user) {

        List<RetrievedChunk> v  = search(query, CANDIDATES, user);        // top 20 by vector
        List<RetrievedChunk> kw = keywordSearch(query, CANDIDATES, user); // up to 20 by keyword
        if (!rerank) {
            return RrfFusion.fuse(v, kw, k);                        // plain RRF, no cross-encoder
        }
        List<RetrievedChunk> fused = RrfFusion.fuse(v, kw, RERANK_CANDIDATES);

        // Wrap rerank in a named tracing span ("rag.rerank") so it shows up clearly in Jaeger,
        // even when no HTTP call happens (PassThroughReranker) or TEI fails open.
        // observe() times the call, records errors, and returns the reranked list unchanged.
        // "candidates" = how many fused chunks were sent to the cross-encoder (low cardinality: safe for metrics).
        return Observation.createNotStarted("rag.rerank", observationRegistry)
                .lowCardinalityKeyValue("candidates", String.valueOf(fused.size()))
                .observe(() -> reranker.rerank(query, fused, k));
    }

    private static String toPgVector(float[] v) {
        StringJoiner sj = new StringJoiner(",", "[", "]");   // separator, prefix, suffix
        for (float f : v) {
            sj.add(String.valueOf(f));                                      // float → String
        }
        return sj.toString();
    }

    private <T> T withAccess(UserAccess user, Supplier<T> query) {
        return tx.execute(status -> {
            jdbcTemplate.execute("SET LOCAL ROLE rag_app");
            jdbcTemplate.execute("SET LOCAL hnsw.iterative_scan = strict_order");
            jdbcTemplate.queryForList(
                    "SELECT set_config('app.departments', ?, true), set_config('app.clearance', ?, true)",
                    String.join(",", user.departments()),
                    String.valueOf(user.clearance()));
            return query.get();
        });
    }
}

