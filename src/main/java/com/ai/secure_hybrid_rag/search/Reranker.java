package com.ai.secure_hybrid_rag.search;

import java.util.List;

public interface Reranker {
    List<RetrievedChunk> rerank(String query, List<RetrievedChunk> candidates, int k);
}
