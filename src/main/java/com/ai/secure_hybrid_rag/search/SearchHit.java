package com.ai.secure_hybrid_rag.search;

import java.util.UUID;

/**
 * One search result: a chunk plus how close it is to the query.
 * similarity = 1 - cosine distance, so 1.0 is identical and higher is better.
 */
public record SearchHit(
        UUID chunkId,
        String title,
        int chunkIndex,
        String content,
        String department,
        short clearanceLevel,
        double similarity
) {
}
