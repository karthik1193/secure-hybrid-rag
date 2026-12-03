package com.ai.secure_hybrid_rag;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

/**
 * Exploration test: calls the real Ollama container (docker compose up -d ollama must be running).
 * Shows that Spring AI's EmbeddingModel returns the same 768-dim vectors we saw with curl.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class EmbeddingExplorationTest {

	@Autowired
	EmbeddingModel embeddingModel;

	@Test
	void embedsTextIntoVectorOfModelDimensions() {
		float[] vector = embeddingModel.embed("How many PTO days do employees get?");

		System.out.println("dimensions = " + vector.length);
		assertThat(vector).hasSize(768);
		assertThat(embeddingModel.dimensions()).isEqualTo(768);
	}

	@Test
	void similarMeaningScoresHigherThanUnrelatedText() {
		float[] question = embeddingModel.embed("How many PTO days do employees get?");
		float[] similar = embeddingModel.embed("vacation allowance for staff");
		float[] unrelated = embeddingModel.embed("rotate the database credentials during an incident");

		double simSimilar = cosine(question, similar);
		double simUnrelated = cosine(question, unrelated);
		System.out.printf("cosine(question, similar)   = %.3f%n", simSimilar);
		System.out.printf("cosine(question, unrelated) = %.3f%n", simUnrelated);

		assertThat(simSimilar).isGreaterThan(simUnrelated);
	}

	// cosine similarity = dot(a, b) / (|a| * |b|); pgvector's <=> returns 1 - this value
	private static double cosine(float[] a, float[] b) {
		double dot = 0, normA = 0, normB = 0;
		for (int i = 0; i < a.length; i++) {
			dot += a[i] * b[i];
			normA += a[i] * a[i];
			normB += b[i] * b[i];
		}
		return dot / (Math.sqrt(normA) * Math.sqrt(normB));
	}
}
