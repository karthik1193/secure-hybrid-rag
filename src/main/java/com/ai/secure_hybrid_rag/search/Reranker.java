package com.ai.secure_hybrid_rag.search;

import java.util.List;

/**
 * Second-pass ordering of a retrieval shortlist. Retrieval (vector + keyword + RRF) is fast but
 * rough; a reranker reads the query and each chunk together and scores relevance more accurately.
 */
public interface Reranker {

    /** Returns at most {@code limit} hits, best first. Must never return chunks not in {@code candidates}. */
    List<SearchHit> rerank(String query, List<SearchHit> candidates, int limit);
}
