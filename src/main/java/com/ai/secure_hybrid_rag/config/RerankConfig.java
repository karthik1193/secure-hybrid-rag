package com.ai.secure_hybrid_rag.config;

import com.ai.secure_hybrid_rag.search.PassThroughReranker;
import com.ai.secure_hybrid_rag.search.Reranker;
import com.ai.secure_hybrid_rag.search.TeiReranker;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.time.Duration;

@Configuration
public class RerankConfig {

    // rag.rerank.enabled=true -> call the TEI cross-encoder (fails open to RRF order)
    @Bean
    @ConditionalOnProperty(name = "rag.rerank.enabled", havingValue = "true")
    Reranker teiReranker(RestClient.Builder builder,   // Spring's builder: already instrumented for tracing
                         @Value("${rag.rerank.base-url}") String baseUrl,
                         @Value("${rag.rerank.connect-timeout}") Duration connectTimeout,
                         @Value("${rag.rerank.read-timeout}") Duration readTimeout) {
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(connectTimeout);
        factory.setReadTimeout(readTimeout);
        RestClient client = builder
                .baseUrl(baseUrl)
                .requestFactory(factory)
                .build();
        return new TeiReranker(client);
    }

    // rag.rerank.enabled=false or missing -> keep the RRF order
    @Bean
    @ConditionalOnProperty(name = "rag.rerank.enabled", havingValue = "false", matchIfMissing = true)
    Reranker passThroughReranker() {
        return new PassThroughReranker();
    }
}
