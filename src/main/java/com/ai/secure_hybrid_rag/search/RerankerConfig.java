package com.ai.secure_hybrid_rag.search;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.time.Duration;

/**
 * rag.rerank.enabled=true  -> TeiReranker (needs the "reranker" compose service)
 * otherwise                -> PassThroughReranker (RRF order)
 */
@Configuration
class RerankerConfig {

    @Bean
    @ConditionalOnProperty(name = "rag.rerank.enabled", havingValue = "true")
    Reranker teiReranker(@Value("${rag.rerank.url}") String url,
                         @Value("${rag.rerank.timeout:5s}") Duration timeout) {
        HttpClient httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(httpClient);
        factory.setReadTimeout(timeout);
        return new TeiReranker(RestClient.builder().baseUrl(url).requestFactory(factory).build());
    }

    @Bean
    @ConditionalOnProperty(name = "rag.rerank.enabled", havingValue = "false", matchIfMissing = true)
    Reranker passThroughReranker() {
        return new PassThroughReranker();
    }
}
