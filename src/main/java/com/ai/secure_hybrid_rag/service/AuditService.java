package com.ai.secure_hybrid_rag.service;

import com.ai.secure_hybrid_rag.search.RetrievedChunk;
import com.ai.secure_hybrid_rag.security.UserAccess;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.UUID;


@Service
public class AuditService {
    private final JdbcTemplate jdbcTemplate;

    public AuditService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public void record(UserAccess user, String mode, List<RetrievedChunk> results) {
        UUID[] ids = results.stream().map(RetrievedChunk::chunkId).toArray(UUID[]::new);
        jdbcTemplate.update(
                "INSERT INTO retrieval_audit (user_sub, mode, chunk_ids) VALUES (?, ?, ?)",
                user.subject(), mode, ids);
    }
}
