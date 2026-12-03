package com.ai.secure_hybrid_rag.search;

import java.util.UUID;

/**
 * One search result.
 * <ul>
 *   <li>score: mode-specific. VECTOR = cosine similarity (1 - distance), KEYWORD = ts_rank_cd,
 *       HYBRID = RRF score. Only compare scores within one mode.</li>
 *   <li>vectorRank / keywordRank: 1-based position in each list, or null if the chunk was not in it.
 *       Lets you see why a hybrid result ranked where it did.</li>
 * </ul>
 */
public record SearchHit(
        UUID chunkId,
        String title,
        int chunkIndex,
        String content,
        String department,
        short clearanceLevel,
        double score,
        Integer vectorRank,
        Integer keywordRank
) {
    SearchHit withRanks(double newScore, Integer newVectorRank, Integer newKeywordRank) {
        return new SearchHit(chunkId, title, chunkIndex, content, department, clearanceLevel,
                newScore, newVectorRank, newKeywordRank);
    }
}
