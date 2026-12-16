package com.ai.secure_hybrid_rag;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

@Import(TestcontainersConfiguration.class)
@SpringBootTest(properties = {
        "rag.jwt.secret=" + TestTokens.SECRET,          // CI has no .env
        "management.tracing.export.enabled=false"})     // no Jaeger on CI
class SecureHybridRagApplicationTests {

	@Test
	void contextLoads() {
	}

}
