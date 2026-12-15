package com.ai.secure_hybrid_rag.ask;

import java.util.List;

public record AskResponse (String answer, List<Citation> citations) {
}
