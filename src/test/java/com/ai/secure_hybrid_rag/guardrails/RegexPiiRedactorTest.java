package com.ai.secure_hybrid_rag.guardrails;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Plain unit test: no Spring context, runs in milliseconds.
 * Covers both directions: PII is removed, and normal text is left alone.
 */
class RegexPiiRedactorTest {

    private final PiiRedactor redactor = new RegexPiiRedactor();

    @Test
    void redactsSsnEmailAndPhone() {
        String input = "Call 555-123-4567 or mail jane@halden.example, SSN 123-45-6789";

        String out = redactor.redact(input);

        assertThat(out).isEqualTo("Call [REDACTED_PHONE] or mail [REDACTED_EMAIL], SSN [REDACTED_SSN]");
    }

    @ParameterizedTest
    @ValueSource(strings = {"555-123-4567", "(555) 123-4567", "555.123.4567", "555 123 4567"})
    void redactsCommonUsPhoneFormats(String phone) {
        String out = redactor.redact("Phone: " + phone);

        assertThat(out).isEqualTo("Phone: [REDACTED_PHONE]");
    }

    @Test
    void redactsEveryOccurrenceNotJustTheFirst() {
        String out = redactor.redact("a@halden.example and b.smith+hr@mail.halden.example");

        assertThat(out).isEqualTo("[REDACTED_EMAIL] and [REDACTED_EMAIL]");
    }

    @Test
    void leavesNormalTextAlone() {
        String input = "Runbook RB-207 updated 2026-11-29, employees get 22 PTO days, ticket 1234-567-8901";

        assertThat(redactor.redact(input)).isEqualTo(input);
    }

    @Test
    void handlesNullAndBlankInput() {
        assertThat(redactor.redact(null)).isNull();
        assertThat(redactor.redact("   ")).isEqualTo("   ");
    }
}
