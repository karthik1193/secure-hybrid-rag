package com.ai.secure_hybrid_rag.service;

import com.ai.secure_hybrid_rag.search.Reranker;
import com.ai.secure_hybrid_rag.search.RetrievedChunk;
import com.ai.secure_hybrid_rag.search.RrfFusion;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.StringJoiner;
import java.util.UUID;

@Service
public class SearchService {

    private final EmbeddingModel embeddingModel;
    private final JdbcTemplate jdbcTemplate;
    private static final int CANDIDATES = 20;
    private static final int RERANK_CANDIDATES = 10;
    private final Reranker reranker;

    public SearchService(EmbeddingModel embeddingModel, JdbcTemplate jdbcTemplate, Reranker reranker) {
        this.embeddingModel =  embeddingModel;
        this.jdbcTemplate = jdbcTemplate;
        this.reranker = reranker;
    }

    public List<RetrievedChunk> search(String query, int k) {
        float[] queryVector = embeddingModel.embed("search_query: " +query);   // which nomic prefix for questions?
        String vec = toPgVector(queryVector);

        String sql = """
        SELECT c.id, d.title, c.chunk_index, c.content, c.department, c.clearance_level,
               1- (c.embedding <=> ?::vector) AS similarity
        FROM chunks c
        JOIN documents d ON d.id = c.document_id
        ORDER BY c.embedding <=>?::vector
        LIMIT ?
        """;

        return jdbcTemplate.query(sql, (rs, rowNum) -> new RetrievedChunk(
                rs.getObject("id", UUID.class),
                rs.getString("title"),
                rs.getInt("chunk_index"),            // chunk_index
                rs.getString("content"),            // content
                rs.getString("department"),            // department
                rs.getShort("clearance_level"),            // clearance_level → short
                rs.getDouble("similarity")             // similarity → double
        ), vec, vec, k);    // one value per ?, in order
    }

    public List<RetrievedChunk> keywordSearch(String query, int k) {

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
        return jdbcTemplate.query(sql, (rs, rowNum) -> new RetrievedChunk(
                rs.getObject("id", UUID.class),
                rs.getString("title"),
                rs.getInt("chunk_index"),
                rs.getString("content"),
                rs.getString("department"),
                rs.getShort("clearance_level"),
                rs.getDouble("score")
        ), query, k);
    }

    public List<RetrievedChunk> hybridSearch(String query, int k) {
        return hybridSearch(query, k, true);
    }

    public List<RetrievedChunk> hybridSearch(String query, int k, boolean rerank) {

        List<RetrievedChunk> v  = search(query, CANDIDATES);        // top 20 by vector
        List<RetrievedChunk> kw = keywordSearch(query, CANDIDATES); // up to 20 by keyword
        if (!rerank) {
            return RrfFusion.fuse(v, kw, k);                        // plain RRF, no cross-encoder
        }
        List<RetrievedChunk> fused = RrfFusion.fuse(v, kw, RERANK_CANDIDATES);
        return reranker.rerank(query, fused, k);
    }

    private static String toPgVector(float[] v) {
        StringJoiner sj = new StringJoiner(",", "[", "]");   // separator, prefix, suffix
        for (float f : v) {
            sj.add(String.valueOf(f));                                      // float → String
        }
        return sj.toString();
    }
}

