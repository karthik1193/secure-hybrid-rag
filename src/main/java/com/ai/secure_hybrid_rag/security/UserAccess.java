package com.ai.secure_hybrid_rag.security;

import org.springframework.security.oauth2.jwt.Jwt;

import java.util.List;

public record UserAccess(String subject, List<String> departments, int clearance) {

        public static UserAccess from(Jwt jwt) {
            List<String> depts = jwt.getClaimAsStringList("departments");
            depts = depts == null ? List.of() : depts.stream()
                    .filter(d -> d != null && !d.isBlank() && !d.contains(","))
                    .toList();
            Object c = jwt.getClaim("clearance");
            int clearance = c instanceof Number n ? n.intValue() : 0;
            if (clearance < 0 || clearance > 3) clearance = 0;
            return new UserAccess(jwt.getSubject(), depts, clearance);
        }

}
