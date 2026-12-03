package com.ai.secure_hybrid_rag.search;

import lombok.extern.slf4j.Slf4j;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.util.ArrayList;
import java.util.List;

/**
 * Cross-encoder reranking via Hugging Face Text Embeddings Inference (TEI) running bge-reranker
 * locally, so chunk text never leaves our infrastructure.
 * <p>
 * Fails open: if the reranker is down or slow, search still answers with the RRF order.
 * Reranking improves quality; it must not take search down with it.
 */
@Slf4j
class TeiReranker implements Reranker {

    record RerankRequest(String query, List<String> texts, boolean truncate) {
    }

    record RerankResult(int index, double score) {
    }

    private final RestClient restClient;
    private final Reranker fallback = new PassThroughReranker();

    TeiReranker(RestClient restClient) {
        this.restClient = restClient;
    }

    @Override
    public List<SearchHit> rerank(String query, List<SearchHit> candidates, int limit) {
        if (candidates.isEmpty()) {
            return candidates;
        }
        List<String> texts = candidates.stream().map(SearchHit::content).toList();
        long start = System.nanoTime();
        try {
            // TEI returns [{index, score}] sorted by score descending; index points into texts.
            List<RerankResult> results = restClient.post()
                    .uri("/rerank")
                    .body(new RerankRequest(query, texts, true))
                    .retrieve()
                    .body(new ParameterizedTypeReference<>() {
                    });
            if (results == null) {
                throw new RestClientException("empty rerank response");
            }

            List<SearchHit> reranked = new ArrayList<>(Math.min(limit, results.size()));
            for (RerankResult r : results) {
                if (reranked.size() == limit) break;
                SearchHit hit = candidates.get(r.index());
                reranked.add(hit.withRanks(r.score(), hit.vectorRank(), hit.keywordRank()));
            }
            log.info("Rerank candidates={} returned={} durationMs={}",
                    candidates.size(), reranked.size(), (System.nanoTime() - start) / 1_000_000);
            return reranked;
        } catch (RestClientException | IndexOutOfBoundsException e) {
            log.warn("Rerank failed, falling back to RRF order reason={}", e.getMessage());
            return fallback.rerank(query, candidates, limit);
        }
    }
}
