package com.ai.secure_hybrid_rag.search;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.util.Comparator;
import java.util.List;

public class TeiReranker implements Reranker{

    private static final Logger log = LoggerFactory.getLogger(TeiReranker.class);
    private final RestClient client;

    public TeiReranker(RestClient client) {
        this.client = client;
    }

    // JSON shapes of TEI's /rerank API
    record RerankRequest(String query, List<String> texts, boolean raw_scores) {}
    record RerankResult(int index, double score) {}

    @Override
    public List<RetrievedChunk> rerank(String query, List<RetrievedChunk> candidates, int k) {

        if (candidates.isEmpty()) return candidates;
        long start = System.nanoTime();
        try {
            List<String> texts = candidates.stream().map(RetrievedChunk::content).toList();

            List<RerankResult> results = client.post()
                    .uri("/rerank")
                    .body(new RerankRequest(query, texts, true))
                    .retrieve()
                    .body(new ParameterizedTypeReference<List<RerankResult>>() {});

            if (results == null) return candidates.stream().limit(k).toList();

            List<RetrievedChunk> reranked = results.stream()
                    .sorted(Comparator.comparingDouble(RerankResult::score).reversed())
                    .limit(k)
                    .map(r -> {
                        RetrievedChunk c = candidates.get(r.index());
                        return new RetrievedChunk(c.chunkId(), c.title(), c.chunkIndex(), c.content(),
                                c.department(), c.clearanceLevel(), r.score());
                    })
                    .toList();

            log.info("Reranked {} candidates to {} in {} ms",
                    candidates.size(), reranked.size(), (System.nanoTime() - start) / 1_000_000);
            return reranked;

        } catch (RestClientException e) {
            log.warn("Reranker unavailable, falling back to RRF order: {}", e.getClass().getSimpleName());
            return candidates.stream().limit(k).toList();   // fail open
        }
    }
}
