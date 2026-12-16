package com.ai.secure_hybrid_rag;

import com.ai.secure_hybrid_rag.security.UserAccess;
import com.ai.secure_hybrid_rag.service.SearchService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Phase 7.2: row-level security holds for every user in every search mode.
 * Calls SearchService directly (no HTTP) against a real Postgres with the real V6 policy.
 * Each test expects EXACTLY the allowed set: missing chunks would be a bug too, not only extra ones.
 */
class RlsLeakTest extends AbstractIntegrationTest {

    private static final String MATRIX = "com.ai.secure_hybrid_rag.AbstractIntegrationTest#accessMatrix";

    @Autowired
    SearchService searchService;

    @Autowired
    TransactionTemplate tx;

    @Test
    void fixtureIsLoadedAndTheSuperuserBypassesRls() {
        // The test connection is the container's superuser, so it sees all rows. That is exactly why
        // the app must switch to rag_app for every search.
        Set<UUID> all = new HashSet<>(jdbcTemplate.queryForList("SELECT id FROM chunks", UUID.class));
        assertThat(all).isEqualTo(ALL);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource(MATRIX)
    void vectorSearchReturnsExactlyTheAllowedChunks(String who, UserAccess user, Set<UUID> allowed) {
        assertThat(ids(searchService.search("anything at all", 20, user))).isEqualTo(allowed);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource(MATRIX)
    void keywordSearchReturnsExactlyTheAllowedChunks(String who, UserAccess user, Set<UUID> allowed) {
        // Every fixture chunk contains "policy", so without RLS this would return all five.
        assertThat(ids(searchService.keywordSearch("policy", 20, user))).isEqualTo(allowed);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource(MATRIX)
    void hybridSearchReturnsExactlyTheAllowedChunks(String who, UserAccess user, Set<UUID> allowed) {
        assertThat(ids(searchService.hybridSearch("policy", 20, false, user))).isEqualTo(allowed);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource(MATRIX)
    void hybridSearchWithRerankStepReturnsExactlyTheAllowedChunks(String who, UserAccess user, Set<UUID> allowed) {
        // Reranker is the pass-through in tests; this covers the fuse-to-10-then-rerank path.
        assertThat(ids(searchService.hybridSearch("policy", 10, true, user))).isEqualTo(allowed);
    }

    @Test
    void ragAppWithNoClaimsSetSeesOnlyPublicChunks() {
        // Default deny: current_setting(..., true) is NULL when unset, so only clearance 0 passes.
        Set<UUID> visible = tx.execute(status -> {
            jdbcTemplate.execute("SET LOCAL ROLE rag_app");
            return new HashSet<>(jdbcTemplate.queryForList("SELECT id FROM chunks", UUID.class));
        });
        assertThat(visible).containsExactly(PUBLIC_Q3);
    }

    @Test
    void claimsDoNotLeakIntoTheNextRequestOnThePooledConnection() {
        // The pool has one connection, so both searches run on the same Postgres session.
        // SET LOCAL / set_config(..., true) must end with each transaction.
        assertThat(ids(searchService.search("anything", 20, CEO))).isEqualTo(ALL);
        assertThat(ids(searchService.search("anything", 20, NOBODY))).containsExactly(PUBLIC_Q3);
    }

    @Test
    void ragAppCannotReadTheAuditLog() {
        assertThatThrownBy(() -> tx.execute(status -> {
            jdbcTemplate.execute("SET LOCAL ROLE rag_app");
            return jdbcTemplate.queryForList("SELECT * FROM retrieval_audit");
        })).isInstanceOf(DataAccessException.class);
    }

    @Test
    void ragAppCannotChangeAccessTags() {
        // Even with every claim, the search role is read-only: it cannot lower a chunk's clearance.
        assertThatThrownBy(() -> tx.execute(status -> {
            jdbcTemplate.execute("SET LOCAL ROLE rag_app");
            return jdbcTemplate.update("UPDATE chunks SET clearance_level = 0");
        })).isInstanceOf(DataAccessException.class);
    }
}
