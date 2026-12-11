package com.agent.acornatlas.support.agent.graph;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.Resource;

/**
 * The escalation summary against the real model ({@code ./mvnw -q verify -Pollama}): thinking
 * is off for this call only, so it answers quickly, in 3 bullets. Loose checks, never wording.
 */
@Tag("ollama")
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:summary;DB_CLOSE_DELAY=-1")
class EscalationSummaryIT {

    @Autowired
    ChatClient.Builder builder;

    @Value("classpath:prompts/escalation-summary.txt")
    Resource summaryPrompt;

    @Test
    void theSummaryComesWithoutThinkingInThreeBullets() {
        long start = System.nanoTime();
        ChatResponse response = EscalationSteps.summaryClient(builder, summaryPrompt).prompt().user("""
                Customer: Maya Chen

                Customer: Where is my order AA-1042? It's been a week.
                Hazel: Parcelway's last scan was 6 days ago; it should arrive in 2 days.
                Customer: This is the THIRD time I'm writing about my late order!""").call().chatResponse();
        long seconds = (System.nanoTime() - start) / 1_000_000_000;

        String text = response.getResult().getOutput().getText();
        Object thinking = response.getResult().getMetadata().get("thinking");
        System.out.println("[summary] " + seconds + " s, thinking: " + (thinking == null ? "none" : "present")
                + ", tokens: " + response.getMetadata().getUsage().getCompletionTokens() + "\n" + text);

        assertThat(thinking).as("no thinking with think disabled").isNull();
        assertThat(text).doesNotContain("<think>");
        assertThat(text.lines().filter(line -> line.strip().startsWith("-")).count()).isEqualTo(3);
    }

}
