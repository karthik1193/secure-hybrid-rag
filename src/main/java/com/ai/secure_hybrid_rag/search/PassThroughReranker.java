package com.ai.secure_hybrid_rag.search;

import java.util.List;

/** Default when no reranker is configured: keeps the RRF order and trims to the limit. */
class PassThroughReranker implements Reranker {

    @Override
    public List<SearchHit> rerank(String query, List<SearchHit> candidates, int limit) {
        return candidates.size() > limit ? List.copyOf(candidates.subList(0, limit)) : candidates;
    }
}
