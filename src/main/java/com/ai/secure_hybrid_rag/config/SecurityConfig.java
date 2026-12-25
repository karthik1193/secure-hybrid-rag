package com.ai.secure_hybrid_rag.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import com.ai.secure_hybrid_rag.ratelimit.RateLimitFilter;
import com.ai.secure_hybrid_rag.ratelimit.RateLimitProperties;
import com.nimbusds.jose.jwk.source.ImmutableSecret;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.SecurityFilterChain;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;

@Configuration
@EnableConfigurationProperties(RateLimitProperties.class)
public class SecurityConfig {

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, RateLimitProperties rateLimit) throws Exception {
        http
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/actuator/health").permitAll()
                        // Uploading is an admin action: stored department/clearance tags drive RLS for everyone.
                        // Spring maps the JWT "scope" claim to SCOPE_* authorities. Must come before /api/**.
                        .requestMatchers(HttpMethod.POST, "/api/documents").hasAuthority("SCOPE_documents:write")
                        // Demo login hands out short-lived tokens for fixed personas (404 when rag.demo.enabled=false).
                        .requestMatchers(HttpMethod.POST, "/api/demo/login").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/demo/personas").permitAll()
                        .requestMatchers("/api/**").authenticated()
                        .requestMatchers("/error").permitAll()
                        // The demo page (static/index.html). Everything it calls is under /api and protected as above.
                        .requestMatchers(HttpMethod.GET, "/", "/index.html").permitAll()
                        .anyRequest().denyAll())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .csrf(csrf -> csrf.disable())
                .oauth2ResourceServer(o -> o.jwt(Customizer.withDefaults()));
        if (rateLimit.enabled()) {
            // After JWT verification (so the subject is known), before authorization and the controllers.
            http.addFilterAfter(new RateLimitFilter(rateLimit), BearerTokenAuthenticationFilter.class);
        }
        return http.build();
    }

    @Bean
    JwtDecoder jwtDecoder(@Value("${rag.jwt.secret}") String secret) {
        return NimbusJwtDecoder.withSecretKey(key(secret))
                .macAlgorithm(MacAlgorithm.HS256)
                .build();
    }

    /** Signs demo tokens with the same key the decoder verifies, so they pass the normal checks. */
    @Bean
    JwtEncoder jwtEncoder(@Value("${rag.jwt.secret}") String secret) {
        return new NimbusJwtEncoder(new ImmutableSecret<>(key(secret)));
    }

    private static SecretKey key(String secret) {
        return new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
    }
}
