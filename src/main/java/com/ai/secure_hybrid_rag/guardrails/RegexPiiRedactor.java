package com.ai.secure_hybrid_rag.guardrails;

import org.springframework.stereotype.Component;

import java.util.List;
import java.util.regex.Pattern;

@Component
public class RegexPiiRedactor implements PiiRedactor{

    private record Rule(Pattern pattern, String label) {}

    private static final List<Rule> RULES = List.of(
            new Rule(Pattern.compile("\\b\\d{3}-\\d{2}-\\d{4}\\b"), "[REDACTED_SSN]"),
            new Rule(Pattern.compile("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}"), "[REDACTED_EMAIL]"),
            new Rule(Pattern.compile("(?:\\(\\d{3}\\)\\s?|\\b\\d{3}[-.\\s])\\d{3}[-.\\s]\\d{4}\\b"), "[REDACTED_PHONE]")
    );

    @Override
    public String redact(String text) {
        if (text == null || text.isBlank()) return text;
        String result = text;
        for (Rule rule : RULES) {
            result = rule.pattern().matcher(result).replaceAll(rule.label());
        }
        return result;
    }
}
