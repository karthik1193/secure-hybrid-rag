package com.ai.secure_hybrid_rag.search;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Reciprocal Rank Fusion: score(chunk) = sum over lists of 1 / (k + rank), rank starting at 1.
 * Uses only ranks, never raw scores, so cosine similarity and ts_rank_cd (different scales)
 * can be merged without normalising. k = 60 is the constant from the original RRF paper;
 * larger k flattens the difference between rank 1 and rank 10.
 */
final class RrfFusion {

    static final int DEFAULT_K = 60;

    private RrfFusion() {
    }

    static List<SearchHit> fuse(List<SearchHit> vectorHits, List<SearchHit> keywordHits, int rrfK, int limit) {
        Map<UUID, SearchHit> base = new LinkedHashMap<>();
        Map<UUID, Integer> vectorRanks = new LinkedHashMap<>();
        Map<UUID, Integer> keywordRanks = new LinkedHashMap<>();

        for (int i = 0; i < vectorHits.size(); i++) {
            SearchHit hit = vectorHits.get(i);
            base.putIfAbsent(hit.chunkId(), hit);
            vectorRanks.put(hit.chunkId(), i + 1);
        }
        for (int i = 0; i < keywordHits.size(); i++) {
            SearchHit hit = keywordHits.get(i);
            base.putIfAbsent(hit.chunkId(), hit);
            keywordRanks.put(hit.chunkId(), i + 1);
        }

        List<SearchHit> fused = new ArrayList<>(base.size());
        for (SearchHit hit : base.values()) {
            Integer vr = vectorRanks.get(hit.chunkId());
            Integer kr = keywordRanks.get(hit.chunkId());
            double score = 0;
            if (vr != null) score += 1.0 / (rrfK + vr);
            if (kr != null) score += 1.0 / (rrfK + kr);
            fused.add(hit.withRanks(score, vr, kr));
        }

        // Highest RRF first; ties broken by best vector rank so results are deterministic.
        fused.sort(Comparator.comparingDouble(SearchHit::score).reversed()
                .thenComparing(h -> h.vectorRank() == null ? Integer.MAX_VALUE : h.vectorRank()));
        return fused.size() > limit ? List.copyOf(fused.subList(0, limit)) : fused;
    }
}
