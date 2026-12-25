package com.ai.secure_hybrid_rag;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.PlainJWT;
import com.nimbusds.jwt.SignedJWT;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.List;

/**
 * Mints JWTs for the integration tests, playing the identity provider (like scripts/mint_token.py).
 * The secret is test-only and passed to the app as rag.jwt.secret by AbstractIntegrationTest.
 */
final class TestTokens {

    /** HS256 needs at least 256 bits (32 bytes) of key. */
    static final String SECRET = "integration-test-only-secret-0123456789-abcdefghij";

    private TestTokens() {
    }

    /** A valid token. Pass null for departments or clearance to leave that claim out. */
    static String valid(String sub, List<String> departments, Integer clearance) {
        return sign(SECRET, claims(sub, departments, clearance, Instant.now().plus(Duration.ofMinutes(10))));
    }

    /** A valid token carrying OAuth2 scopes (space separated), e.g. "documents:write" for admin upload. */
    static String withScope(String sub, List<String> departments, Integer clearance, String scope) {
        JWTClaimsSet base = claims(sub, departments, clearance, Instant.now().plus(Duration.ofMinutes(10)));
        return sign(SECRET, new JWTClaimsSet.Builder(base).claim("scope", scope).build());
    }

    /** Same claims, signed with a key the app does not know. */
    static String signedWithWrongSecret(String sub, List<String> departments, Integer clearance) {
        return sign("a-completely-different-secret-0123456789-abcdefghij",
                claims(sub, departments, clearance, Instant.now().plus(Duration.ofMinutes(10))));
    }

    /** Expired 5 minutes ago (more than Spring's default 60 s clock skew). */
    static String expired(String sub, List<String> departments, Integer clearance) {
        return sign(SECRET, claims(sub, departments, clearance, Instant.now().minus(Duration.ofMinutes(5))));
    }

    /** "alg": "none": no signature at all. A classic JWT attack; must be rejected. */
    static String unsigned(String sub, List<String> departments, Integer clearance) {
        return new PlainJWT(claims(sub, departments, clearance, Instant.now().plus(Duration.ofMinutes(10)))).serialize();
    }

    private static JWTClaimsSet claims(String sub, List<String> departments, Integer clearance, Instant expiresAt) {
        JWTClaimsSet.Builder b = new JWTClaimsSet.Builder()
                .subject(sub)
                .issueTime(new Date())
                .expirationTime(Date.from(expiresAt));
        if (departments != null) {
            b.claim("departments", departments);
        }
        if (clearance != null) {
            b.claim("clearance", clearance);
        }
        return b.build();
    }

    private static String sign(String secret, JWTClaimsSet claims) {
        try {
            SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims);
            jwt.sign(new MACSigner(secret.getBytes(StandardCharsets.UTF_8)));
            return jwt.serialize();
        } catch (JOSEException e) {
            throw new IllegalStateException("could not sign test token", e);
        }
    }
}
