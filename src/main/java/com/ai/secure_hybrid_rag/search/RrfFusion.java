package com.ai.secure_hybrid_rag.search;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class RrfFusion {
    static final int K = 60;

    public static List<RetrievedChunk> fuse(List<RetrievedChunk> vector,
                                              List<RetrievedChunk> keyword,
                                              int limit) {
        Map<UUID, Double> scores = new HashMap<>();
        Map<UUID, RetrievedChunk> chunks = new HashMap<>();

        addRanks(vector,  scores, chunks);
        addRanks(keyword, scores, chunks);
        return scores.entrySet().stream()
                .sorted(Map.Entry.<UUID, Double>comparingByValue().reversed())
                .limit(limit)
                .map(e -> {
                    RetrievedChunk chunk = chunks.get(e.getKey());
                    return new RetrievedChunk(chunk.chunkId(), chunk.title(), chunk.chunkIndex(), chunk.content(),
                            chunk.department(), chunk.clearanceLevel(), e.getValue());
                }).toList();
    }

    private static void addRanks(List<RetrievedChunk> list,
                                 Map<UUID, Double> scores,
                                 Map<UUID, RetrievedChunk> chunks) {
        for (int i = 0; i < list.size(); i++) {
            RetrievedChunk c = list.get(i);
            int rank = i+1;
            scores.merge(c.chunkId(), 1.0 / (K + rank), Double::sum);
            chunks.putIfAbsent(c.chunkId(), c);
        }
    }
}