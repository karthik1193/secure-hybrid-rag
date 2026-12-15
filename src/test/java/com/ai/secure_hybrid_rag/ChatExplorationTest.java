package com.ai.secure_hybrid_rag;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

/**
 * Exploration test: calls the real chat model selected by spring.ai.model.chat
 * (Ollama qwen2.5:3b by default; docker compose up -d ollama must be running).
 * Shows the ChatClient chain we use for /api/ask: prompt -> user -> call -> content.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class ChatExplorationTest {

	@Autowired
	ChatClient.Builder builder;

	@Autowired
	ChatModel chatModel;   // exactly one exists, because spring.ai.model.chat picks the provider

	@Test
	void chatModelAnswersAShortPrompt() {
		long start = System.currentTimeMillis();

		String reply = builder.build()
				.prompt()
				.user("Reply with exactly one word: pong")
				.call()
				.content();

		long ms = System.currentTimeMillis() - start;
		System.out.println("model = " + chatModel.getClass().getSimpleName()
				+ ", reply = " + reply + ", took " + ms + " ms");

		assertThat(reply).isNotBlank();
		assertThat(reply.toLowerCase()).contains("pong");
	}

	@Test
	void systemPromptConstrainsTheAnswer() {
		// Preview of 6.2: the system message sets the rules, the user message carries the question.
		String reply = builder.build()
				.prompt()
				.system("Answer only from the context. If the context does not contain the answer, reply exactly: NOT_FOUND."
						+ "\n\nContext:\n[1] Employees receive 22 days of paid time off per year.")
				.user("What is the capital of France?")
				.call()
				.content();

		System.out.println("off-context question -> " + reply);
		assertThat(reply).contains("NOT_FOUND");
	}
}
