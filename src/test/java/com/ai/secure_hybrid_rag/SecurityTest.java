package com.ai.secure_hybrid_rag;

import org.junit.jupiter.api.Test;

import java.net.http.HttpResponse;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Phase 7.3: the HTTP edge. Tokens are minted by TestTokens and sent over real HTTP,
 * so this covers SecurityConfig, the HS256 decoder, UserAccess.from(jwt) and the audit log together.
 */
class SecurityTest extends AbstractIntegrationTest {

    private static final String SEARCH = "/api/search?q=policy&mode=vector&k=20";

    @Test
    void healthIsPublic() {
        assertThat(get("/actuator/health", null).statusCode()).isEqualTo(200);
    }

    @Test
    void searchWithoutTokenIs401() {
        assertThat(get(SEARCH, null).statusCode()).isEqualTo(401);
    }

    @Test
    void malformedTokenIs401() {
        assertThat(get(SEARCH, "not-a-jwt").statusCode()).isEqualTo(401);
    }

    @Test
    void tokenSignedWithAnotherKeyIs401() {
        String forged = TestTokens.signedWithWrongSecret("mallory", List.of("hr", "finance", "engineering", "qa"), 3);
        assertThat(get(SEARCH, forged).statusCode()).isEqualTo(401);
    }

    @Test
    void expiredTokenIs401() {
        assertThat(get(SEARCH, TestTokens.expired("alice", List.of("hr"), 1)).statusCode()).isEqualTo(401);
    }

    @Test
    void unsignedAlgNoneTokenIs401() {
        String none = TestTokens.unsigned("mallory", List.of("hr", "finance", "engineering", "qa"), 3);
        assertThat(get(SEARCH, none).statusCode()).isEqualTo(401);
    }

    @Test
    void validTokenSeesOnlyItsOwnChunks() {
        HttpResponse<String> res = get(SEARCH, TestTokens.valid("alice", List.of("hr"), 1));

        assertThat(res.statusCode()).isEqualTo(200);
        assertBodyHasExactly(res.body(), Set.of(PUBLIC_Q3, HR_LEAVE));
    }

    @Test
    void tokenWithoutAccessClaimsSeesOnlyPublicChunks() {
        HttpResponse<String> res = get(SEARCH, TestTokens.valid("someone", null, null));

        assertThat(res.statusCode()).isEqualTo(200);
        assertBodyHasExactly(res.body(), Set.of(PUBLIC_Q3));
    }

    @Test
    void outOfRangeClearanceIsTreatedAsZero() {
        // UserAccess clamps anything outside 0..3 to 0, so "clearance": 9 must not unlock everything.
        HttpResponse<String> res = get(SEARCH, TestTokens.valid("alice", List.of("hr"), 9));

        assertThat(res.statusCode()).isEqualTo(200);
        assertBodyHasExactly(res.body(), Set.of(PUBLIC_Q3));
    }

    @Test
    void commaInDepartmentClaimDoesNotGrantExtraDepartments() {
        // Regression: departments are comma-joined before set_config, so "hr,finance" used to unlock finance too.
        HttpResponse<String> res = get(SEARCH, TestTokens.valid("mallory", List.of("hr,finance"), 3));

        assertThat(res.statusCode()).isEqualTo(200);
        assertBodyHasExactly(res.body(), Set.of(PUBLIC_Q3));
    }

    @Test
    void commaDepartmentIsDroppedButValidDepartmentsStillWork() {
        HttpResponse<String> res = get(SEARCH, TestTokens.valid("alice", List.of("hr", "x,finance"), 1));

        assertThat(res.statusCode()).isEqualTo(200);
        assertBodyHasExactly(res.body(), Set.of(PUBLIC_Q3, HR_LEAVE));
    }

    @Test
    void validationErrorsReturn400Not403() {
        // Regression: denyAll() used to block the /error forward and turn every 400 into a 403.
        String token = TestTokens.valid("alice", List.of("hr"), 1);
        assertThat(get("/api/search?q=%20", token).statusCode()).isEqualTo(400);
        assertThat(get("/api/search?q=policy&mode=bogus", token).statusCode()).isEqualTo(400);
    }

    @Test
    void everySearchIsAuditedWithTheTokenSubjectAndReturnedChunks() {
        get(SEARCH, TestTokens.valid("alice", List.of("hr"), 1));

        assertThat(latestAudit()).containsEntry("user_sub", "alice").containsEntry("mode", "vector");
        assertThat(latestAuditChunkIds()).isEqualTo(Set.of(PUBLIC_Q3, HR_LEAVE));
    }

    // --- upload is admin-only (scope documents:write); no real file is sent, so nothing is ingested ---

    @Test
    void uploadWithoutTokenIs401() {
        assertThat(postJson("/api/documents", "{}", null).statusCode()).isEqualTo(401);
    }

    @Test
    void uploadWithValidTokenButNoScopeIs403() {
        // Authenticated (valid signature) but not authorized: even a CEO-level token needs the scope.
        String ceo = TestTokens.valid("ceo", List.of("hr", "finance", "engineering", "qa"), 3);
        assertThat(postJson("/api/documents", "{}", ceo).statusCode()).isEqualTo(403);
    }

    @Test
    void uploadWithWriteScopePassesSecurity() {
        // Gets past security; the request itself is invalid (no multipart file), so the app answers 4xx/5xx, not 401/403.
        String admin = TestTokens.withScope("admin", List.of(), 0, "documents:write");
        assertThat(postJson("/api/documents", "{}", admin).statusCode()).isNotIn(401, 403);
    }

    @Test
    void writeScopeIsNotNeededForSearch() {
        assertThat(get(SEARCH, TestTokens.valid("alice", List.of("hr"), 1)).statusCode()).isEqualTo(200);
    }

    private static void assertBodyHasExactly(String body, Set<UUID> allowed) {
        for (UUID id : ALL) {
            if (allowed.contains(id)) {
                assertThat(body).as("should contain %s", id).contains(id.toString());
            } else {
                assertThat(body).as("must not contain %s", id).doesNotContain(id.toString());
            }
        }
    }
}
