package com.ai.secure_hybrid_rag.guardrails;

public interface InputGuard {
    boolean isSuspicious(String question);
}
