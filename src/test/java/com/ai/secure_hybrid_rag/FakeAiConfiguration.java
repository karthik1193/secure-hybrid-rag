package com.ai.secure_hybrid_rag;

import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.Embedding;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.embedding.EmbeddingRequest;
import org.springframework.ai.embedding.EmbeddingResponse;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Replaces Ollama in the integration tests, so they need only Docker for Postgres.
 * Both fakes are @Primary, so the app's services get them instead of the Ollama beans
 * (which are still created, but never called).
 */
@TestConfiguration(proxyBeanMethods = false)
class FakeAiConfiguration {

    @Bean
    @Primary
    FakeEmbeddingModel fakeEmbeddingModel() {
        return new FakeEmbeddingModel();
    }

    @Bean
    @Primary
    FakeChatModel fakeChatModel() {
        return new FakeChatModel();
    }

    /** Returns the same 768-dim vector for every text, matching the fixture's embeddings. */
    static class FakeEmbeddingModel implements EmbeddingModel {

        static float[] vector() {
            float[] v = new float[768];
            Arrays.fill(v, 0.1f);
            return v;
        }

        @Override
        public EmbeddingResponse call(EmbeddingRequest request) {
            List<Embedding> out = new ArrayList<>();
            for (int i = 0; i < request.getInstructions().size(); i++) {
                out.add(new Embedding(vector(), i));
            }
            return new EmbeddingResponse(out);
        }

        @Override
        public float[] embed(Document document) {
            return vector();
        }

        @Override
        public int dimensions() {
            return 768;
        }
    }

    /**
     * Answers with a scripted reply and records every prompt it receives,
     * so tests can check exactly what text would have reached a real LLM.
     */
    static class FakeChatModel implements ChatModel {

        private final List<Prompt> prompts = new CopyOnWriteArrayList<>();
        private volatile String reply = "I can't find that in the documents you have access to.";

        void reply(String reply) {
            this.reply = reply;
        }

        List<Prompt> prompts() {
            return prompts;
        }

        /** System + user text of the last prompt, as the model would have read it. */
        String lastPromptText() {
            return prompts.getLast().getContents();
        }

        void reset() {
            prompts.clear();
            reply = "I can't find that in the documents you have access to.";
        }

        @Override
        public ChatResponse call(Prompt prompt) {
            prompts.add(prompt);
            return new ChatResponse(List.of(new Generation(new AssistantMessage(reply))));
        }
    }
}
