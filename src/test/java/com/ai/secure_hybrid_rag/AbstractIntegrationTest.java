package com.ai.secure_hybrid_rag;

import com.ai.secure_hybrid_rag.search.RetrievedChunk;
import com.ai.secure_hybrid_rag.security.UserAccess;
import org.junit.jupiter.params.provider.Arguments;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.jdbc.Sql;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.params.provider.Arguments.arguments;

/**
 * Shared setup for the integration tests. Every subclass uses exactly this configuration,
 * so Spring starts ONE application context and ONE Postgres container for all of them.
 *
 * Real: Postgres + pgvector (Testcontainers), all Flyway migrations incl. the RLS policy,
 * Spring Security with HS256 JWTs, the HTTP layer on a random port.
 * Fake: embeddings and chat (FakeAiConfiguration); reranker off (PassThroughReranker).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "rag.jwt.secret=" + TestTokens.SECRET,
        "rag.rerank.enabled=false",
        // Leak tests ask many times as the same users; RateLimitTest turns limits on in its own context.
        "rag.rate-limit.enabled=false",
        "management.tracing.export.enabled=false",
        // One pooled connection: every request reuses it, so a session setting that leaked
        // from one user's request into the next would be caught by the tests.
        "spring.datasource.hikari.maximum-pool-size=1"
})
@Import({TestcontainersConfiguration.class, FakeAiConfiguration.class})
@Sql("/rls-test-data.sql")
abstract class AbstractIntegrationTest {

    // Chunk ids from rls-test-data.sql
    static final UUID PUBLIC_Q3   = UUID.fromString("00000000-0000-0000-0000-000000000c01"); // finance, 0
    static final UUID HR_LEAVE    = UUID.fromString("00000000-0000-0000-0000-000000000c02"); // hr, 1
    static final UUID HR_SALARY   = UUID.fromString("00000000-0000-0000-0000-000000000c03"); // hr, 2
    static final UUID FIN_JUNIPER = UUID.fromString("00000000-0000-0000-0000-000000000c04"); // finance, 3
    static final UUID ENG_RUNBOOK = UUID.fromString("00000000-0000-0000-0000-000000000c05"); // engineering, 1
    static final Set<UUID> ALL = Set.of(PUBLIC_Q3, HR_LEAVE, HR_SALARY, FIN_JUNIPER, ENG_RUNBOOK);

    /** The unique word inside each chunk's text, used to check what reached the LLM prompt. */
    static final Map<UUID, String> MARKER = Map.of(
            PUBLIC_Q3, "alphapublic",
            HR_LEAVE, "bravoleave",
            HR_SALARY, "charliesalary",
            FIN_JUNIPER, "deltajuniper",
            ENG_RUNBOOK, "echorunbook");

    static final UserAccess ALICE      = new UserAccess("alice", List.of("hr"), 1);
    static final UserAccess HR_MANAGER = new UserAccess("bob", List.of("hr"), 2);
    static final UserAccess FINANCE    = new UserAccess("fay", List.of("finance"), 1);
    static final UserAccess ENGINEER   = new UserAccess("erin", List.of("engineering"), 1);
    static final UserAccess CEO        = new UserAccess("ceo", List.of("hr", "finance", "engineering", "qa"), 3);
    static final UserAccess NOBODY     = new UserAccess("nobody", List.of(), 0);

    /** Who may see what. The single source of truth for every leak test. */
    static Stream<Arguments> accessMatrix() {
        return Stream.of(
                arguments("alice (hr, employee)", ALICE, Set.of(PUBLIC_Q3, HR_LEAVE)),
                arguments("bob (hr, manager)", HR_MANAGER, Set.of(PUBLIC_Q3, HR_LEAVE, HR_SALARY)),
                arguments("fay (finance, employee: below the memo's clearance)", FINANCE, Set.of(PUBLIC_Q3)),
                arguments("erin (engineering, employee)", ENGINEER, Set.of(PUBLIC_Q3, ENG_RUNBOOK)),
                arguments("ceo (all departments, executive)", CEO, ALL),
                arguments("nobody (no claims: default deny)", NOBODY, Set.of(PUBLIC_Q3)));
    }

    private static final HttpClient HTTP = HttpClient.newHttpClient();

    @Value("${local.server.port}")
    int port;

    @Autowired
    JdbcTemplate jdbcTemplate;

    static Set<UUID> ids(List<RetrievedChunk> chunks) {
        return chunks.stream().map(RetrievedChunk::chunkId).collect(Collectors.toSet());
    }

    HttpResponse<String> get(String pathAndQuery, String token) {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create("http://localhost:" + port + pathAndQuery)).GET();
        return send(b, token);
    }

    HttpResponse<String> postJson(String path, String json, String token) {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json));
        return send(b, token);
    }

    private static HttpResponse<String> send(HttpRequest.Builder b, String token) {
        if (token != null) {
            b.header("Authorization", "Bearer " + token);
        }
        try {
            return HTTP.send(b.build(), HttpResponse.BodyHandlers.ofString());
        } catch (IOException | InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Mode and chunk ids of the newest audit row. */
    Map<String, Object> latestAudit() {
        return jdbcTemplate.queryForMap(
                "SELECT user_sub, mode, cardinality(chunk_ids) AS n FROM retrieval_audit ORDER BY id DESC LIMIT 1");
    }

    Set<UUID> latestAuditChunkIds() {
        return new HashSet<>(jdbcTemplate.queryForList(
                "SELECT unnest(chunk_ids) FROM retrieval_audit WHERE id = (SELECT max(id) FROM retrieval_audit)",
                UUID.class));
    }
}
