package com.ai.secure_hybrid_rag;

import com.ai.secure_hybrid_rag.ingestion.IngestionResult;
import com.ai.secure_hybrid_rag.service.IngestionService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.FileSystemResource;

import java.util.List;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Phase 7.5: PII redaction end to end. Ingests the fictional HR records sample through the real
 * IngestionService (PDF reader, redactor, splitter, JPA) and checks what was actually stored.
 * Known gaps of the regex redactor (names, undashed SSN, card number) are not asserted here:
 * they are documented in the README as the reason for an NER-based redactor.
 */
class PiiIngestionTest extends AbstractIntegrationTest {

    private static final Pattern DASHED_SSN = Pattern.compile("\\b\\d{3}-\\d{2}-\\d{4}\\b");
    private static final Pattern EMAIL = Pattern.compile("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}");
    private static final Pattern PHONE = Pattern.compile("(?:\\(\\d{3}\\)\\s?|\\b\\d{3}[-.\\s])\\d{3}[-.\\s]\\d{4}\\b");

    @Autowired
    IngestionService ingestionService;

    @Test
    void storedChunksContainRedactionMarkersAndNoDashedSsnEmailOrPhone() {
        IngestionResult result = ingestionService.ingest(
                new FileSystemResource("samples/hr-employee-records.pdf"), "HR Employee Records", "hr", (short) 2);

        List<String> stored = jdbcTemplate.queryForList(
                "SELECT content FROM chunks WHERE document_id = ?", String.class, result.getId());
        String all = String.join("\n", stored);

        assertThat(stored).isNotEmpty();
        assertThat(all).contains("[REDACTED_SSN]", "[REDACTED_EMAIL]", "[REDACTED_PHONE]");
        assertThat(DASHED_SSN.matcher(all).find()).as("dashed SSN stored").isFalse();
        assertThat(EMAIL.matcher(all).find()).as("email stored").isFalse();
        assertThat(PHONE.matcher(all).find()).as("phone number stored").isFalse();
    }
}
