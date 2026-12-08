package com.ai.secure_hybrid_rag.search;

import java.util.List;

public class PassThroughReranker implements Reranker{

    @Override
    public List<RetrievedChunk> rerank(String query, List<RetrievedChunk> candidates, int k) {

        return candidates.stream().limit(k).toList();
    }
}
