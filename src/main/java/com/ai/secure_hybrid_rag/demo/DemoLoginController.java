package com.ai.secure_hybrid_rag.demo;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.Map;

/**
 * Demo-only token issuer. With a real IdP (Okta, Entra ID, Keycloak) this class disappears:
 * the IdP signs tokens and the app only verifies them. Off unless rag.demo.enabled=true,
 * and then the endpoints simply don't exist (404).
 */
@RestController
@RequestMapping("/api/demo")
@ConditionalOnProperty(name = "rag.demo.enabled", havingValue = "true")
@EnableConfigurationProperties(DemoProperties.class)
public class DemoLoginController {

    private static final Logger log = LoggerFactory.getLogger(DemoLoginController.class);

    public record LoginRequest(String persona) {}
    public record LoginResponse(String token, long expiresInSeconds) {}

    private final DemoProperties props;
    private final JwtEncoder encoder;

    public DemoLoginController(DemoProperties props, JwtEncoder encoder) {
        this.props = props;
        this.encoder = encoder;
    }

    /** What a visitor can pick from. Public: names and access levels only. */
    @GetMapping("/personas")
    public Map<String, DemoProperties.Persona> personas() {
        return props.personas();
    }

    @PostMapping("/login")
    public LoginResponse login(@RequestBody LoginRequest req) {
        String name = req == null ? null : req.persona();
        DemoProperties.Persona p = name == null ? null : props.personas().get(name);
        if (p == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "unknown persona");
        }
        Instant now = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .subject("demo-" + name)
                .issuedAt(now)
                .expiresAt(now.plus(props.tokenTtl()))
                .claim("departments", p.departments())
                .claim("clearance", p.clearance())
                .build();
        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
        String token = encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
        log.info("Demo login persona={}", name); // never log the token
        return new LoginResponse(token, props.tokenTtl().toSeconds());
    }
}
