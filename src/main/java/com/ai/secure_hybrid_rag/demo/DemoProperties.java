package com.ai.secure_hybrid_rag.demo;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.List;
import java.util.Map;

/**
 * Fixed demo users. Visitors pick a persona by NAME; they never send claims,
 * so nobody can ask for "hr + clearance 3, please".
 */
@ConfigurationProperties("rag.demo")
public record DemoProperties(boolean enabled, Duration tokenTtl, Map<String, Persona> personas) {

    public DemoProperties {
        tokenTtl = tokenTtl == null ? Duration.ofMinutes(15) : tokenTtl;
        personas = personas == null ? Map.of() : Map.copyOf(personas);
    }

    public record Persona(String description, List<String> departments, int clearance) {
        public Persona {
            departments = departments == null ? List.of() : List.copyOf(departments);
        }
    }
}
