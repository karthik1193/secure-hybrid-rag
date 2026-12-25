package com.ai.secure_hybrid_rag;

import org.junit.jupiter.api.Test;

import java.net.http.HttpResponse;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

class DemoLoginTest extends AbstractIntegrationTest {

    private static final String SEARCH = "/api/search?q=policy&mode=vector&k=20";
    private static final Pattern TOKEN = Pattern.compile("\"token\"\\s*:\\s*\"([^\"]+)\"");

    private String login(String persona) {
        HttpResponse<String> r = postJson("/api/demo/login", "{\"persona\":\"" + persona + "\"}", null);
        assertThat(r.statusCode()).isEqualTo(200);
        assertThat(r.body()).contains("\"expiresInSeconds\":900");
        Matcher m = TOKEN.matcher(r.body());
        assertThat(m.find()).isTrue();
        return m.group(1);
    }

    @Test
    void aliceDemoTokenSeesExactlyAlicesChunks() {
        HttpResponse<String> r = get(SEARCH, login("alice"));
        assertThat(r.statusCode()).isEqualTo(200);
        assertThat(r.body()).contains(PUBLIC_Q3.toString(), HR_LEAVE.toString())
                .doesNotContain(HR_SALARY.toString(), FIN_JUNIPER.toString(), ENG_RUNBOOK.toString());
    }

    @Test
    void ceoDemoTokenSeesEverything() {
        String body = get(SEARCH, login("ceo")).body();
        ALL.forEach(id -> assertThat(body).contains(id.toString()));
    }

    @Test
    void auditShowsDemoSubject() {
        get(SEARCH, login("erin"));
        assertThat(latestAudit().get("user_sub")).isEqualTo("demo-erin");
    }

    @Test
    void unknownPersonaIs400() {
        assertThat(postJson("/api/demo/login", "{\"persona\":\"root\"}", null).statusCode()).isEqualTo(400);
    }

    @Test
    void cannotRequestClaimsDirectly() {
        // Extra fields are ignored; without a known persona there is no token.
        String body = "{\"departments\":[\"finance\"],\"clearance\":3}";
        assertThat(postJson("/api/demo/login", body, null).statusCode()).isEqualTo(400);
    }

    @Test
    void demoTokenCannotUpload() {
        assertThat(postJson("/api/documents", "{}", login("ceo")).statusCode()).isEqualTo(403);
    }

    @Test
    void personasAreListedPublicly() {
        HttpResponse<String> r = get("/api/demo/personas", null);
        assertThat(r.statusCode()).isEqualTo(200);
        assertThat(r.body()).contains("alice", "ceo").doesNotContain("token");
    }

    @Test
    void demoPageIsPublic() {
        HttpResponse<String> r = get("/", null);
        assertThat(r.statusCode()).isEqualTo(200);
        assertThat(r.body()).contains("Secure Hybrid RAG");
    }
}
