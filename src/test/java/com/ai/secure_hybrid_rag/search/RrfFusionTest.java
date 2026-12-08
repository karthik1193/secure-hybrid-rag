package com.ai.secure_hybrid_rag.search;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

/**
 * Plain unit test: no Spring, DB or Ollama.
 * RRF score per list = 1 / (60 + rank), summed across lists.
 */
class RrfFusionTest {

    private static final double EPS = 1e-9;

    // Stable id per name, and a deliberately wrong original score (0.99) so we can
    // prove fuse() replaces it with the fused score.
    private static RetrievedChunk chunk(String name) {
        UUID id = UUID.nameUUIDFromBytes(name.getBytes(StandardCharsets.UTF_8));
        return new RetrievedChunk(id, name, 0, "text", "hr", (short) 1, 0.99);
    }

    private static List<String> titles(List<RetrievedChunk> chunks) {
        return chunks.stream().map(RetrievedChunk::title).toList();
    }

    private final RetrievedChunk a = chunk("A");
    private final RetrievedChunk b = chunk("B");
    private final RetrievedChunk c = chunk("C");

    @Test
    void chunkInBothListsRanksFirst() {
        List<RetrievedChunk> result = RrfFusion.fuse(List.of(a, b), List.of(b, c), 3);

        assertThat(titles(result)).containsExactly("B", "A", "C");
        assertThat(result.get(0).similarity()).isCloseTo(1.0 / 62 + 1.0 / 61, within(EPS));
        assertThat(result.get(1).similarity()).isCloseTo(1.0 / 61, within(EPS));
        assertThat(result.get(2).similarity()).isCloseTo(1.0 / 62, within(EPS));
    }

    @Test
    void emptyKeywordListKeepsVectorOrder() {
        List<RetrievedChunk> result = RrfFusion.fuse(List.of(a, b, c), List.of(), 3);

        assertThat(titles(result)).containsExactly("A", "B", "C");
    }

    @Test
    void emptyVectorListKeepsKeywordOrder() {
        List<RetrievedChunk> result = RrfFusion.fuse(List.of(), List.of(c, a), 2);

        assertThat(titles(result)).containsExactly("C", "A");
    }

    @Test
    void bothListsEmptyReturnsEmpty() {
        assertThat(RrfFusion.fuse(List.of(), List.of(), 5)).isEmpty();
    }

    @Test
    void respectsLimit() {
        List<RetrievedChunk> result = RrfFusion.fuse(List.of(a, b), List.of(b, c), 2);

        assertThat(titles(result)).containsExactly("B", "A");
    }

    @Test
    void limitLargerThanCandidatesReturnsAllUniqueChunks() {
        List<RetrievedChunk> result = RrfFusion.fuse(List.of(a, b), List.of(b, c), 10);

        assertThat(result).hasSize(3);
    }

    @Test
    void replacesOriginalScoreWithFusedScore() {
        List<RetrievedChunk> result = RrfFusion.fuse(List.of(a), List.of(), 1);

        assertThat(result.get(0).similarity()).isCloseTo(1.0 / 61, within(EPS));
    }

    @Test
    void keepsChunkFieldsUnchanged() {
        RetrievedChunk fused = RrfFusion.fuse(List.of(a), List.of(a), 1).get(0);

        assertThat(fused.chunkId()).isEqualTo(a.chunkId());
        assertThat(fused.title()).isEqualTo(a.title());
        assertThat(fused.content()).isEqualTo(a.content());
        assertThat(fused.department()).isEqualTo(a.department());
        assertThat(fused.clearanceLevel()).isEqualTo(a.clearanceLevel());
    }
}
