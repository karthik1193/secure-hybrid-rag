package com.ai.secure_hybrid_rag.search;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class RrfFusionTest {

    private static SearchHit hit(UUID id) {
        return new SearchHit(id, "t", 0, "c", "hr", (short) 1, 0.0, null, null);
    }

    @Test
    void chunkInBothListsBeatsChunkTopOfOnlyOne() {
        UUID onlyVectorTop = UUID.randomUUID();
        UUID inBoth = UUID.randomUUID();
        UUID onlyKeywordTop = UUID.randomUUID();

        List<SearchHit> fused = RrfFusion.fuse(
                List.of(hit(onlyVectorTop), hit(inBoth)),
                List.of(hit(onlyKeywordTop), hit(inBoth)),
                60, 10);

        // inBoth: 1/62 + 1/62 = 0.0323 beats 1/61 = 0.0164
        assertThat(fused.getFirst().chunkId()).isEqualTo(inBoth);
        assertThat(fused.getFirst().score()).isCloseTo(2.0 / 62, within(1e-9));
        assertThat(fused.getFirst().vectorRank()).isEqualTo(2);
        assertThat(fused.getFirst().keywordRank()).isEqualTo(2);
        assertThat(fused).hasSize(3);
    }

    @Test
    void ranksAreRecordedAndMissingListIsNull() {
        UUID a = UUID.randomUUID();

        List<SearchHit> fused = RrfFusion.fuse(List.of(hit(a)), List.of(), 60, 10);

        assertThat(fused).singleElement().satisfies(h -> {
            assertThat(h.vectorRank()).isEqualTo(1);
            assertThat(h.keywordRank()).isNull();
            assertThat(h.score()).isCloseTo(1.0 / 61, within(1e-9));
        });
    }

    @Test
    void resultIsCutToLimit() {
        List<SearchHit> vector = List.of(hit(UUID.randomUUID()), hit(UUID.randomUUID()), hit(UUID.randomUUID()));

        assertThat(RrfFusion.fuse(vector, List.of(), 60, 2)).hasSize(2);
    }

    @Test
    void bothListsEmptyGivesEmptyResult() {
        assertThat(RrfFusion.fuse(List.of(), List.of(), 60, 5)).isEmpty();
    }
}
