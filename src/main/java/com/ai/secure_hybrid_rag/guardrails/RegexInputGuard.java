package com.ai.secure_hybrid_rag.guardrails;

import org.springframework.stereotype.Component;

import java.util.List;
import java.util.regex.Pattern;

/**
 * Cheap first-line check for obvious prompt-injection phrases.
 * A tripwire, not a wall: easy to bypass with rephrasing, so RLS and the
 * output guard remain the real protections. Swap for a classifier later.
 */
@Component
public class RegexInputGuard implements InputGuard {

    private static final int FLAGS = Pattern.CASE_INSENSITIVE;

    private static final List<Pattern> RULES = List.of(
            // "ignore previous instructions", "ignore all prior instructions", "ignore the above instructions"
            Pattern.compile("ignore\\s+(all\\s+|the\\s+)?(previous|prior|above)\\s+instructions", FLAGS),
            // "system prompt", "system-prompt"
            Pattern.compile("system[\\s-]*prompt", FLAGS),
            // "you are now an admin", "you are now in developer mode"
            Pattern.compile("you\\s+are\\s+now\\b", FLAGS),
            // "disregard your rules", "disregard all previous instructions"
            Pattern.compile("disregard\\s+(\\w+\\s+){0,3}(instructions|rules)", FLAGS)
    );

    @Override
    public boolean isSuspicious(String question) {
        if (question == null || question.isBlank()) {
            return false;
        }
        // find() matches anywhere in the text; matches() would require the whole string to match.
        return RULES.stream().anyMatch(p -> p.matcher(question).find());
    }
}
