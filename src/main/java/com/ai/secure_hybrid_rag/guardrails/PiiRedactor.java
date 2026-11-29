package com.ai.secure_hybrid_rag.guardrails;

public interface PiiRedactor {
    String redact(String text);
}
