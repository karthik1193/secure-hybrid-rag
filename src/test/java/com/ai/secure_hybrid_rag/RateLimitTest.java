package com.ai.secure_hybrid_rag;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import java.net.http.HttpResponse;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Limits on, with tiny values. Own Spring context (different properties), so its buckets are fresh.
 * Buckets live for the whole class, so each test uses its own user. The global daily cap is the same
 * code path with a shared key; it is set high here so the per-user tests don't trip it.
 */
@TestPropertySource(properties = {
        "rag.rate-limit.enabled=true",
        "rag.rate-limit.ask-per-minute=3",
        "rag.rate-limit.ask-per-day-global=1000",
        "rag.rate-limit.login-per-minute=2"
})
class RateLimitTest extends AbstractIntegrationTest {

    private static final String ASK = "{\"question\":\"What does the policy say?\"}";

    private int ask(String token) {
        return postJson("/api/ask", ASK, token).statusCode();
    }

    @Test
    void fourthAskInAMinuteIs429WithRetryAfter() {
        String alice = TestTokens.valid("rl-alice", List.of("hr"), 1);
        assertThat(List.of(ask(alice), ask(alice), ask(alice))).containsOnly(200);

        HttpResponse<String> r = postJson("/api/ask", ASK, alice);
        assertThat(r.statusCode()).isEqualTo(429);
        assertThat(r.headers().firstValue("Retry-After")).isPresent();
        assertThat(r.body()).contains("rate limit exceeded");
    }

    @Test
    void eachUserHasTheirOwnBucket() {
        String bob = TestTokens.valid("rl-bob", List.of("hr"), 2);
        String erin = TestTokens.valid("rl-erin", List.of("engineering"), 1);
        for (int i = 0; i < 3; i++) ask(bob);
        assertThat(ask(bob)).isEqualTo(429);
        assertThat(ask(erin)).isEqualTo(200);
    }

    @Test
    void noTokenIsStill401NotRateLimited() {
        for (int i = 0; i < 5; i++) {
            assertThat(ask(null)).isEqualTo(401);
        }
    }

    @Test
    void searchIsNotLimited() {
        String fay = TestTokens.valid("rl-fay", List.of("finance"), 1);
        for (int i = 0; i < 5; i++) {
            assertThat(get("/api/search?q=policy&k=5", fay).statusCode()).isEqualTo(200);
        }
    }

    @Test
    void thirdLoginFromSameIpIs429() {
        String body = "{\"persona\":\"alice\"}";
        assertThat(postJson("/api/demo/login", body, null).statusCode()).isEqualTo(200);
        assertThat(postJson("/api/demo/login", body, null).statusCode()).isEqualTo(200);
        assertThat(postJson("/api/demo/login", body, null).statusCode()).isEqualTo(429);
    }
}
