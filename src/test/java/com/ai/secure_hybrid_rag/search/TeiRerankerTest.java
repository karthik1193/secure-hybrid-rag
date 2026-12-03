package com.ai.secure_hybrid_rag.search;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.springframework.http.HttpMethod.POST;

class TeiRerankerTest {

    private MockRestServiceServer server;
    private TeiReranker reranker;

    private final SearchHit first = hit("first in RRF", 1, 1);
    private final SearchHit second = hit("second in RRF", 2, null);
    private final SearchHit third = hit("third in RRF", null, 2);

    private static SearchHit hit(String content, Integer vectorRank, Integer keywordRank) {
        return new SearchHit(UUID.randomUUID(), "t", 0, content, "hr", (short) 1, 0.03, vectorRank, keywordRank);
    }

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://tei");
        server = MockRestServiceServer.bindTo(builder).build();
        reranker = new TeiReranker(builder.build());
    }

    @Test
    void reordersByCrossEncoderScoreAndKeepsRanks() {
        server.expect(requestTo("http://tei/rerank")).andExpect(method(POST))
                .andRespond(withSuccess("""
                        [{"index":2,"score":0.91},{"index":0,"score":0.40},{"index":1,"score":0.02}]
                        """, MediaType.APPLICATION_JSON));

        List<SearchHit> result = reranker.rerank("q", List.of(first, second, third), 2);

        assertThat(result).extracting(SearchHit::content).containsExactly("third in RRF", "first in RRF");
        assertThat(result.getFirst().score()).isEqualTo(0.91);
        assertThat(result.getFirst().keywordRank()).isEqualTo(2);
        server.verify();
    }

    @Test
    void failsOpenToRrfOrderWhenRerankerErrors() {
        server.expect(requestTo("http://tei/rerank")).andRespond(withServerError());

        List<SearchHit> result = reranker.rerank("q", List.of(first, second, third), 2);

        assertThat(result).containsExactly(first, second);
    }

    @Test
    void emptyCandidatesSkipTheCall() {
        assertThat(reranker.rerank("q", List.of(), 5)).isEmpty();
        server.verify(); // no request expected
    }
}
